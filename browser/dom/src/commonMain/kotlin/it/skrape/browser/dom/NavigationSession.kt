package it.skrape.browser.dom

import io.ktor.http.*
import it.skrape.browser.BrowserFailure
import it.skrape.browser.protocol.WorkerWire
import it.skrape.fetcher.Method
import it.skrape.fetcher.Request
import it.skrape.fetcher.SkrapeResponse
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

private fun resourceAddress(value: String): Url? = try {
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

internal class DocumentResponse(
    val url: Url,
    val response: SkrapeResponse,
    val binaryBody: ByteArray?,
    val redirected: Boolean,
)

/** The bundled worker also consumes binary resources. Text-only renderers keep their existing port. */
internal interface ResourceServices : DocumentServices {
    suspend fun loadResource(url: String): DocumentResponse?

    override suspend fun resource(url: String): String? = loadResource(url)?.response?.body
}

internal class NavigationSession(
    private val initial: Request,
    private val fetch: suspend (Request) -> SkrapeResponse,
    private val allowExternalResource: (String) -> Boolean = { false },
    val trace: TraceRecorder? = null,
    private val allowUrl: (String) -> Boolean,
) {
    private val origin = address(initial.url)
    private val started = TimeSource.Monotonic.markNow()
    private val jar = SessionCookies()
    private var remainingRequests = MAX_REQUESTS
    private var remainingBytes = MAX_TOTAL_BYTES

    fun services(document: Url): DocumentServices = object : ResourceServices {
        override suspend fun loadResource(url: String): DocumentResponse? {
            val target = resourceAddress(url)?.takeIf { allowed(it, document) } ?: return null
            return load(target, resourceOwner = document).takeIf { it.response.status.code in successful }
        }

        override fun cookies(): String = jar.header(document, script = true)
        override fun setCookie(value: String): Unit = jar.store(document, value, script = true)
    }

    suspend fun navigate(destination: Url?): DocumentResponse {
        val target = destination ?: origin
        requireBrowser(allowed(target), "Destination denied")
        return if (destination == null) load(origin, initial.method, initial.body) else load(destination)
    }

    private fun allowed(target: Url, owner: Url? = null): Boolean {
        val url = target.networkUrl
        return allowUrl(url) && (owner == null || owner.sameOrigin(target) || allowExternalResource(url))
    }

    // The first target has already passed the document or resource policy. Check each redirect here.
    private suspend fun load(
        target: Url,
        initialMethod: Method = Method.GET,
        initialBody: String? = null,
        resourceOwner: Url? = null,
    ): DocumentResponse {
        var url = target
        var method = initialMethod
        var body = initialBody
        val trustedOwner = resourceOwner == null || origin.sameOrigin(resourceOwner)
        repeat(MAX_HOPS) { index ->
            requireBrowser(--remainingRequests >= 0, "Request limit exceeded")
            rejectProxyOrigin(url)
            val response = fetch(hop(url, method, body, trustedOwner && origin.sameOrigin(url)))
            val binary = response.binaryBody
            accept(url, response, binary?.size)
            val status = response.status.code
            trace?.responses?.add(
                DomResponse(url.networkUrl, method, response, resourceOwner == null, binary),
            )
            val location = response.header("Location")
            if (!initial.followRedirects || status !in redirectCodes || location == null) {
                return DocumentResponse(url, response, binary, redirected = index > 0)
            }
            if (redirectAsGet(status, method)) {
                method = Method.GET
                body = null
            }
            val next = url.redirect(location)
            requireBrowser(body == null || url.sameOrigin(next), "Cannot redirect a request body to another origin")
            requireBrowser(allowed(next, resourceOwner), "Redirect destination denied")
            url = next
        }
        throw BrowserFailure("Redirect limit exceeded")
    }

    private fun accept(url: Url, response: SkrapeResponse, binarySize: Int?) {
        val bytes = binarySize ?: response.body.run {
            requireBrowser(length <= WorkerWire.DOCUMENT_BYTES, "Response size limit exceeded")
            encodeToByteArray().size
        }
        remainingBytes -= bytes
        requireBrowser(bytes <= WorkerWire.DOCUMENT_BYTES && remainingBytes >= 0, "Response size limit exceeded")
        response.headerValues("Set-Cookie").forEach { jar.store(url, it) }
    }

    private fun rejectProxyOrigin(url: Url) {
        initial.proxyConfig?.let { (val host, val port) ->
            requireBrowser(
                !host.equals(url.host.removeSurrounding("[", "]"), true) || port != url.port,
                "Cannot use the proxy as a page origin",
            )
        }
    }

    private fun hop(url: Url, method: Method, body: String?, trusted: Boolean): Request {
        val template = if (trusted) initial else Request(proxyConfig = initial.proxyConfig)
        val headers = buildMap {
            for ((val key, val value) in template.headers) {
                if (body != null || !key.equals("Content-Type", ignoreCase = true)) put(key, value)
            }
            val cookies = jar.header(url)
            if (cookies.isNotEmpty()) put("Cookie", cookies)
        }
        return template.copy(
            url = url.networkUrl,
            method = method,
            body = body,
            headers = headers,
            followRedirects = false,
            timeout = (initial.timeout - started.elapsedNow()).inWholeMilliseconds.coerceAtLeast(1).milliseconds,
        )
    }

    private companion object {
        const val MAX_HOPS = 10
        const val MAX_REQUESTS = 144
        const val MAX_TOTAL_BYTES = 16 shl 20
        val successful = 200..299
        val redirectCodes = setOf(301, 302, 303, 307, 308)
    }
}
