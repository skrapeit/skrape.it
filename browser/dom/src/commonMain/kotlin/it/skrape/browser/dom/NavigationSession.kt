package it.skrape.browser.dom

import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import it.skrape.browser.BrowserFailure
import it.skrape.browser.protocol.Destination
import it.skrape.browser.protocol.ResourceRequest
import it.skrape.browser.protocol.WorkerWire
import it.skrape.fetcher.Method
import it.skrape.fetcher.Request
import it.skrape.fetcher.SkrapeResponse
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

internal const val MAX_SESSION_REQUESTS = 144
internal const val MAX_SESSION_BYTES = 16 shl 20
internal val redirectCodes = setOf(301, 302, 303, 307, 308)

private fun redirectAsGet(status: Int, method: Method): Boolean = when (status) {
    HttpStatusCode.SeeOther.value -> method != Method.HEAD
    HttpStatusCode.MovedPermanently.value, HttpStatusCode.Found.value -> method == Method.POST
    else -> false
}

internal class DocumentResponse(
    val url: Url,
    val response: SkrapeResponse,
    val binaryBody: ByteArray?,
    val redirected: Boolean,
    val opaque: Boolean = false,
    val cors: Boolean = false,
)

/** The bundled worker also consumes binary resources. Text-only renderers keep their existing port. */
internal interface ResourceServices : DocumentServices {
    val contentPolicy: ContentPolicy?
    suspend fun loadResource(
        url: String,
        request: ResourceRequest = ResourceRequest(Destination.FETCH),
    ): DocumentResponse?

    override suspend fun resource(url: String): String? = loadResource(url)?.response?.body
}

/** A render can trace, record, replay or measure, never more than one. */
internal sealed interface RenderCapture

private fun RenderCapture?.deniedResource(): DocumentResponse? {
    if (this is FixtureReplay) reject("resource denied")
    if (this is FixtureRecorder) omit(DomOmission.DENIED)
    return null
}

private class ResourceContext(val owner: Url, val request: ResourceRequest, val access: ResourceLoad?)

/** A skipped hop still consumes the session's request budget, just like a dispatched hop. */
internal class SessionRequests(
    val capture: RenderCapture? = null,
    private val skippedResources: ResourceSkips = ResourceSkips.NONE,
) {
    private var remaining = MAX_SESSION_REQUESTS

    fun count() {
        requireBrowser(--remaining >= 0, "Request limit exceeded")
    }

    fun skip(request: Request, resource: ResourceRequest?): Boolean {
        if (!skippedResources.matches(request, resource)) return false
        capture.deniedResource()
        count()
        return true
    }
}

internal class NavigationSession(
    private val initial: Request,
    private val fetch: (suspend (Request) -> SkrapeResponse)?,
    private val allowExternalResource: (String) -> Boolean = { false },
    private val requests: SessionRequests = SessionRequests(),
    private val policy: ResourcePolicy = ResourcePolicy.SAME_ORIGIN,
    private val allowUrl: (String) -> Boolean,
) {
    private val capture = requests.capture
    val trace = capture as? TraceRecorder
    val replay = capture as? FixtureReplay
    private val recording = capture as? FixtureRecorder
    private val origin = address(initial.url)
    private val started = TimeSource.Monotonic.markNow()
    private val jar = SessionCookies()
    private val preflights = Preflights()
    private var remainingBytes = MAX_SESSION_BYTES

    fun services(document: Url, headers: List<String> = emptyList()): ResourceServices = object : ResourceServices {
        override val contentPolicy =
            if (policy == ResourcePolicy.SAME_ORIGIN) null else ContentPolicy(document, headers)

        override suspend fun loadResource(url: String, request: ResourceRequest): DocumentResponse? {
            val address = resourceAddress(url)
            val options = request.options(policy)
            if (address == null || options == null) return capture.deniedResource()
            val target = contentPolicy?.upgrade(address) ?: address
            val access = contentPolicy?.let {
                val extended = policy == ResourcePolicy.BROWSER_WITH_REQUESTS
                ResourceLoad(document, request.copy(fetch = options), it, extended)
            }
            val approved = if (access == null) allowed(target, document) else permitted(access, target)
            val context = ResourceContext(document, request, access)
            return if (!approved) capture.deniedResource()
            else load(target, Method.valueOf(options.method), options.body, context)?.takeIf {
                val usable = access?.usable(it.response) ?: (it.response.status.code in successful)
                if (!usable) replay?.rejectResponse("unavailable resource")
                usable
            }
        }

        override fun cookies(): String = jar.header(document, script = true)
        override fun setCookie(value: String) {
            replay?.reject("cookie write")
            jar.store(document, value, script = true)
        }
    }

    suspend fun navigate(destination: Url?): DocumentResponse {
        val target = destination ?: origin
        requireBrowser(allowed(target), "Destination denied")
        return checkNotNull(if (destination == null) load(origin, initial.method, initial.body) else load(destination))
    }

    private fun allowed(target: Url, owner: Url? = null): Boolean {
        val url = target.networkUrl
        val permitted = allowUrl(url) && (owner == null || owner.sameOrigin(target) || allowExternalResource(url))
        if (!permitted) replay?.reject(if (owner == null) "destination denied" else "resource denied")
        return permitted
    }

    private fun permitted(access: ResourceLoad, target: Url, previous: Url? = null): Boolean =
        access.permits(target, previous) && allowUrl(target.networkUrl)

    // The first target has already passed the document or resource policy. Check each redirect here.
    @Suppress("ReturnCount") // A denied hop must stop before following its Location.
    private suspend fun load(
        target: Url,
        initialMethod: Method = Method.GET,
        initialBody: String? = null,
        resource: ResourceContext? = null,
    ): DocumentResponse? {
        var url = target
        var method = initialMethod
        var body = initialBody
        val access = resource?.access
        val resourceOwner = resource?.owner
        repeat(MAX_HOPS) { index ->
            url.requireDistinctOrigin(initial.proxyConfig)
            if (access != null && !preflightAllowed(url, access, method)) return capture.deniedResource()
            val request = hop(url, method, body, resourceOwner, access)
            if (requests.skip(request, resource?.request)) return null
            val pending = recording?.begin(request, resource?.request, access)
            val response = dispatch(request, resource)
            val binary = response.binaryBody
            accept(url, response, binary?.size, access)
            val status = response.status.code
            if (access != null && !access.accepts(response)) {
                replay?.rejectResponse("response denied")
                pending?.deny(status)
                return null
            }
            trace?.responses?.add(
                DomResponse(url.networkUrl, method, response, resourceOwner == null, binary),
            )
            val location = response.header("Location")
            if (!initial.followRedirects || status !in redirectCodes || location == null) {
                pending?.capture(response, binary, access)
                return DocumentResponse(
                    url, response, binary, redirected = index > 0, opaque = access?.opaque == true,
                    cors = access?.origin != null,
                )
            }
            if (redirectAsGet(status, method)) {
                method = Method.GET
                access?.dropBodyHeaders()
                body = null
            }
            val next = url.redirect(location, body, access)
            if (next == null || (access != null && !permitted(access, next, url))) {
                replay?.rejectResponse("redirect denied")
                pending?.deny(status)
                return null
            }
            if (access == null) {
                requireBrowser(allowed(next, resourceOwner), "Redirect destination denied")
            }
            pending?.capture(response, binary)
            url = next
        }
        throw BrowserFailure("Redirect limit exceeded")
    }

    private suspend fun dispatch(request: Request, resource: ResourceContext? = null): SkrapeResponse {
        // The prevalidated replay cursor enforces the same limit and remembers every extra attempt.
        if (replay != null) return replay.next(request, resource?.request, resource?.access)
        requests.count()
        val transport = checkNotNull(fetch)
        return if (capture is TransportMetrics) capture.measure(request, transport) else transport(request)
    }

    private suspend fun preflightAllowed(url: Url, access: ResourceLoad, method: Method): Boolean =
        preflights.permits(url.networkUrl, access, method) { headers ->
            // Never derive OPTIONS from a credentialed template, follow Location or store cookies.
            val response = dispatch(Request(
                url = url.networkUrl,
                method = Method.OPTIONS,
                proxyConfig = initial.proxyConfig,
                headers = headers,
                timeout = remainingTime(),
                followRedirects = false,
            ))
            val bytes = response.binaryBody
            charge(response, bytes?.size)
            recording?.omit(DomOmission.UNSUPPORTED_REQUEST, Method.OPTIONS, response.status.code)
            trace?.responses?.add(DomResponse(url.networkUrl, Method.OPTIONS, response, false, bytes))
            response
        }

    private fun accept(url: Url, response: SkrapeResponse, binarySize: Int?, access: ResourceLoad?) {
        charge(response, binarySize)
        if (access?.sendCredentials == false) return
        response.headerValues("Set-Cookie").forEach { jar.store(url, it, crossSite = access?.crossSite == true) }
    }

    private fun charge(response: SkrapeResponse, binarySize: Int?) {
        val bytes = binarySize ?: response.body.run {
            requireBrowser(length <= WorkerWire.DOCUMENT_BYTES, "Response size limit exceeded")
            encodeToByteArray().size
        }
        remainingBytes -= bytes
        requireBrowser(bytes <= WorkerWire.DOCUMENT_BYTES && remainingBytes >= 0, "Response size limit exceeded")
        if (capture is TransportMetrics) capture.responseBytes += bytes
    }

    private fun hop(
        url: Url,
        method: Method,
        body: String?,
        resourceOwner: Url?,
        access: ResourceLoad?,
    ): Request {
        val credentials = access?.sendCredentials != false
        val trustedOwner = resourceOwner == null || origin.sameOrigin(resourceOwner)
        val trusted = access?.useInitialCredentials != false && trustedOwner && origin.sameOrigin(url)
        val template = if (trusted) initial else Request(proxyConfig = initial.proxyConfig)
        val headers = buildMap {
            for ((val key, val value) in template.headers) {
                if (body != null || !key.equals("Content-Type", ignoreCase = true)) put(key, value)
            }
            if (access != null) applyPageHeaders(access, method)
            val cookies = if (credentials) jar.header(url, crossSite = access?.crossSite == true) else ""
            if (cookies.isNotEmpty()) put("Cookie", cookies)
        }
        return template.copy(
            url = url.networkUrl,
            method = method,
            body = body,
            headers = headers,
            followRedirects = false,
            timeout = remainingTime(),
        )
    }

    private fun remainingTime() =
        (initial.timeout - started.elapsedNow()).inWholeMilliseconds.coerceAtLeast(1).milliseconds

    private companion object {
        const val MAX_HOPS = 10
        val successful = 200..299
    }
}

private fun MutableMap<String, String>.applyPageHeaders(access: ResourceLoad, method: Method) {
    for ([name, value] in access.headers) {
        keys.firstOrNull { it.equals(name, true) }?.let { remove(it) }
        put(name, value)
    }
    val origin = access.origin ?: access.owner.serializedOrigin.takeIf {
        method != Method.GET && method != Method.HEAD
    }
    if (origin != null) {
        keys.removeAll { it.equals("Origin", true) }
        put("Origin", origin)
    }
}
