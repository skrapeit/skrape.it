package it.skrape.browser.dom

import io.ktor.http.*
import it.skrape.browser.BrowserFailure
import it.skrape.browser.protocol.Destination
import it.skrape.browser.protocol.ResourceRequest
import it.skrape.browser.protocol.WorkerWire
import it.skrape.fetcher.Method
import it.skrape.fetcher.Request
import it.skrape.fetcher.SkrapeResponse
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

internal fun resourceAddress(value: String): Url? = try {
    address(value)
} catch (_: BrowserFailure) {
    null
} catch (_: URLParserException) {
    null
} catch (_: IllegalArgumentException) {
    null
}

private fun redirectAsGet(status: Int, method: Method): Boolean = when (status) {
    HttpStatusCode.SeeOther.value -> method != Method.HEAD
    HttpStatusCode.MovedPermanently.value, HttpStatusCode.Found.value -> method == Method.POST
    else -> false
}

internal fun address(value: String): Url {
    val authority = value.substringAfter("://", "").substringBefore('/').substringBefore('?').substringBefore('#')
    requireBrowser(
        value.length <= WorkerWire.URL_BYTES && (value.startsWith("http://") || value.startsWith("https://")) &&
            value.none { it <= ' ' || it == '\\' } && authority.isNotEmpty() &&
            authority.none { it == '@' || it == '%' } && !authority.startsWith(':'),
        "Invalid HTTP address",
    )
    return URLBuilder(value).apply {
        if ("/." in value || "/%" in value) resolveDotSegments()
        preserveQueryOrder(value)
    }.build()
}

// Ktor joins relative redirects without removing dot segments. Apply the URL policy to
// the resolved path, preserving encoded slashes, empty segments and trailing slashes.
private fun URLBuilder.resolveDotSegments() {
    val decoded = pathSegments
    val encoded = encodedPathSegments
    encodedPathSegments = buildList {
        decoded.forEachIndexed { index, segment ->
            when (segment) {
                "." -> Unit
                ".." -> if (size > 1) removeLast()
                else -> add(encoded[index])
            }
        }
        if (decoded.lastOrNull() == "." || decoded.lastOrNull() == "..") add("")
    }
}

// Ktor groups values by key and drops repeated flags. Keep the encoded query intact as HttpFetcher does.
private fun URLBuilder.preserveQueryOrder(raw: String) {
    val query = raw.substringBefore('#').substringAfter('?', "")
    if ('&' !in query || query == build().encodedQuery) return
    encodedParameters.clear()
    encodedParameters.appendAll(query, emptyList())
}

internal fun Url.sameOrigin(other: Url): Boolean =
    protocol == other.protocol && host.equals(other.host, true) && port == other.port

internal val Url.networkUrl: String get() = toString().substringBefore('#')

internal fun Url.pageUrl(): String {
    if (encodedPath.isNotEmpty()) return toString()
    val address = toString()
    val authority = address.substringBefore('?').substringBefore('#')
    return authority + "/" + address.removePrefix(authority)
}

private fun Url.redirect(location: String): Url {
    val keepQuery = location.isEmpty() || location.startsWith('#')
    val target = URLBuilder(this).apply {
        if (!keepQuery) {
            parameters.clear()
            trailingQuery = false
        }
        takeFrom(location)
        preserveQueryOrder(if (keepQuery) this@redirect.networkUrl else location)
    }
    return address(target.buildString())
}

private fun Url.redirect(location: String, body: String?, access: ResourceLoad?): Url? {
    val target = redirect(location)
    val next = access?.policy?.upgrade(target) ?: target
    if (body == null || sameOrigin(next)) return next
    if (access == null) throw BrowserFailure("Cannot redirect a request body to another origin")
    return null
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

internal class NavigationSession(
    private val initial: Request,
    private val fetch: suspend (Request) -> SkrapeResponse,
    private val allowExternalResource: (String) -> Boolean = { false },
    val trace: TraceRecorder? = null,
    private val policy: ResourcePolicy = ResourcePolicy.SAME_ORIGIN,
    private val allowUrl: (String) -> Boolean,
) {
    private val origin = address(initial.url)
    private val started = TimeSource.Monotonic.markNow()
    private val jar = SessionCookies()
    private val preflights = Preflights()
    private var remainingRequests = MAX_REQUESTS
    private var remainingBytes = MAX_TOTAL_BYTES

    fun services(document: Url, headers: List<String> = emptyList()): DocumentServices = object : ResourceServices {
        override val contentPolicy =
            if (policy == ResourcePolicy.SAME_ORIGIN) null else ContentPolicy(document, headers)

        override suspend fun loadResource(url: String, request: ResourceRequest): DocumentResponse? {
            val target = resourceAddress(url)?.let { contentPolicy?.upgrade(it) ?: it }
            val options = request.options(policy)
            if (target == null || options == null) return null
            val extended = policy == ResourcePolicy.BROWSER_WITH_REQUESTS
            val access = contentPolicy?.let { ResourceLoad(document, request.copy(fetch = options), it, extended) }
            val permitted = if (access == null) allowed(target, document)
            else access.permits(target) && allowUrl(target.networkUrl)
            return if (!permitted) null else {
                load(target, Method.valueOf(options.method), options.body, document, access)?.takeIf {
                    access?.usable(it.response) ?: (it.response.status.code in successful)
                }
            }
        }

        override fun cookies(): String = jar.header(document, script = true)
        override fun setCookie(value: String): Unit = jar.store(document, value, script = true)
    }

    suspend fun navigate(destination: Url?): DocumentResponse {
        val target = destination ?: origin
        requireBrowser(allowed(target), "Destination denied")
        return checkNotNull(if (destination == null) load(origin, initial.method, initial.body) else load(destination))
    }

    private fun allowed(target: Url, owner: Url? = null): Boolean {
        val url = target.networkUrl
        return allowUrl(url) && (owner == null || owner.sameOrigin(target) || allowExternalResource(url))
    }

    // The first target has already passed the document or resource policy. Check each redirect here.
    @Suppress("ReturnCount") // A denied hop must stop before following its Location.
    private suspend fun load(
        target: Url,
        initialMethod: Method = Method.GET,
        initialBody: String? = null,
        resourceOwner: Url? = null,
        access: ResourceLoad? = null,
    ): DocumentResponse? {
        var url = target
        var method = initialMethod
        var body = initialBody
        val trustedOwner = resourceOwner == null || origin.sameOrigin(resourceOwner)
        repeat(MAX_HOPS) { index ->
            rejectProxyOrigin(url)
            if (access != null && !preflightAllowed(url, access, method)) return null
            val response = dispatch(hop(url, method, body, trustedOwner, access))
            val binary = response.binaryBody
            accept(url, response, binary?.size, access)
            if (access != null && !access.accepts(response)) return null
            val status = response.status.code
            trace?.responses?.add(
                DomResponse(url.networkUrl, method, response, resourceOwner == null, binary),
            )
            val location = response.header("Location")
            if (!initial.followRedirects || status !in redirectCodes || location == null) {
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
            val next = url.redirect(location, body, access) ?: return null
            if (access == null) {
                requireBrowser(allowed(next, resourceOwner), "Redirect destination denied")
            } else if (!access.permits(next, url) || !allowUrl(next.networkUrl)) {
                return null
            }
            url = next
        }
        throw BrowserFailure("Redirect limit exceeded")
    }

    private suspend fun dispatch(request: Request): SkrapeResponse {
        requireBrowser(--remainingRequests >= 0, "Request limit exceeded")
        return fetch(request)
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
    }

    private fun rejectProxyOrigin(url: Url) {
        initial.proxyConfig?.let { (val host, val port) ->
            requireBrowser(
                !host.equals(url.host.removeSurrounding("[", "]"), true) || port != url.port,
                "Cannot use the proxy as a page origin",
            )
        }
    }

    private fun hop(
        url: Url,
        method: Method,
        body: String?,
        trustedOwner: Boolean,
        access: ResourceLoad?,
    ): Request {
        val credentials = access?.sendCredentials != false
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
        const val MAX_REQUESTS = 144
        const val MAX_TOTAL_BYTES = 16 shl 20
        val successful = 200..299
        val redirectCodes = setOf(301, 302, 303, 307, 308)
    }
}

private fun MutableMap<String, String>.applyPageHeaders(access: ResourceLoad, method: Method) {
    for ((name, value) in access.headers) {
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
