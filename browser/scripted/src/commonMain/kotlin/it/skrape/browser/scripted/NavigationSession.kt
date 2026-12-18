package it.skrape.browser.scripted

import io.ktor.http.*
import it.skrape.browser.BrowserFailure
import it.skrape.fetcher.Method
import it.skrape.fetcher.Request
import it.skrape.fetcher.SkrapeResponse
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

private const val MAX_ADDRESS = 8192
internal const val MAX_ACTIONS = 64

private fun resourceAddress(value: String): Url? = try {
    address(value)
} catch (_: BrowserFailure) {
    null
} catch (_: URLParserException) {
    null
}

private fun redirectAsGet(status: Int, method: Method): Boolean = when (status) {
    HttpStatusCode.SeeOther.value -> method != Method.HEAD
    HttpStatusCode.MovedPermanently.value, HttpStatusCode.Found.value -> method == Method.POST
    else -> false
}

internal fun address(raw: String): Url {
    val value = raw.substringBefore('#')
    val authority = value.substringAfter("://", "").substringBefore('/').substringBefore('?')
    requireBrowser(
        value.length <= MAX_ADDRESS && (value.startsWith("http://") || value.startsWith("https://")) &&
            value.none { it <= ' ' || it == '\\' } && authority.isNotEmpty() &&
            authority.none { it == '@' || it == '%' } && !authority.startsWith(':'),
        "Invalid HTTP address",
    )
    return Url(value)
}

internal fun Url.sameOrigin(other: Url): Boolean =
    protocol == other.protocol && host.equals(other.host, true) && port == other.port

internal fun Url.pageUrl(): String = if (encodedPath.isEmpty()) {
    toString().substringBefore('?') + "/" + encodedQuery.takeIf { it.isNotEmpty() }?.let { "?$it" }.orEmpty()
} else {
    toString()
}

internal class NavigationSession(
    private val initial: Request,
    private val fetch: suspend (Request) -> SkrapeResponse,
    private val allowExternalResource: (String) -> Boolean = { false },
    private val allowUrl: (String) -> Boolean,
) {
    private val origin = address(initial.url)
    private val started = TimeSource.Monotonic.markNow()
    private val jar = SessionCookies()
    private var remainingRequests = MAX_REQUESTS
    private var remainingBytes = MAX_TOTAL_BYTES

    fun services(document: Url): DocumentServices = object : DocumentServices {
        override suspend fun resource(url: String): String? {
            val target = resourceAddress(url)?.takeIf {
                val name = it.toString()
                allowUrl(name) && (document.sameOrigin(it) || allowExternalResource(name))
            } ?: return null
            val request = initial.copy(url = target.toString(), method = Method.GET, body = null)
            val response = navigate(request, document).second
            return response.body.takeIf { response.status.code in successful }
        }

        override fun cookies(): String = jar.header(document, script = true)
        override fun setCookie(value: String): Unit = jar.store(document, value, script = true)
    }

    suspend fun navigate(request: Request, resourceOwner: Url? = null): Pair<Url, SkrapeResponse> {
        var url = address(request.url)
        var method = request.method
        var body = request.body
        repeat(MAX_HOPS) { hopIndex ->
            requireBrowser(--remainingRequests >= 0, "Request limit exceeded")
            // The first resource has already been authorized by DocumentServices.
            if (resourceOwner == null || hopIndex > 0) validateTarget(url, resourceOwner)
            rejectProxyOrigin(url)
            val trusted = origin.sameOrigin(url) && (resourceOwner == null || origin.sameOrigin(resourceOwner))
            val response = fetch(hop(url, method, body, trusted))
            val bytes = response.body.encodeToByteArray().size
            remainingBytes -= bytes
            requireBrowser(bytes <= MAX_BODY_BYTES && remainingBytes >= 0, "Response size limit exceeded")
            response.headerValues("Set-Cookie").forEach { cookie -> jar.store(url, cookie) }
            val status = response.status.code
            val location = response.header("Location")
            if (!initial.followRedirects || status !in redirectCodes || location == null) return url to response
            if (redirectAsGet(status, method)) {
                method = Method.GET
                body = null
            }
            val target = address(URLBuilder(url).apply {
                parameters.clear()
                takeFrom(location)
            }.buildString())
            requireBrowser(body == null || url.sameOrigin(target), "Cannot redirect a request body to another origin")
            url = target
        }
        throw BrowserFailure("Redirect limit exceeded")
    }

    private fun validateTarget(url: Url, owner: Url?) {
        val name = url.toString()
        requireBrowser(allowUrl(name), "Destination denied")
        if (owner != null && !owner.sameOrigin(url)) {
            requireBrowser(allowExternalResource(name), "Cross-origin resource redirect denied")
        }
    }

    private fun rejectProxyOrigin(url: Url) {
        initial.proxyConfig?.let { [_, host, port] ->
            requireBrowser(
                !host.equals(url.host.removeSurrounding("[", "]"), true) || port != url.port,
                "Cannot use the proxy as a page origin",
            )
        }
    }

    private fun hop(url: Url, method: Method, body: String?, trusted: Boolean): Request {
        val headers = buildMap {
            if (trusted) putAll(initial.headers.filterKeys { body != null || !it.equals("Content-Type", true) })
            val cookies = jar.header(url)
            if (cookies.isNotEmpty()) put("Cookie", cookies)
        }
        return initial.copy(
            url = url.toString(), method = method, body = body, headers = headers, followRedirects = false,
            timeout = (initial.timeout - started.elapsedNow()).inWholeMilliseconds.coerceAtLeast(1).milliseconds,
            authentication = initial.authentication.takeIf { trusted },
            cookies = if (trusted) initial.cookies else emptyMap(),
        )
    }

    private companion object {
        const val MAX_HOPS = 10
        const val MAX_REQUESTS = 144
        const val MAX_BODY_BYTES = 4 shl 20
        const val MAX_TOTAL_BYTES = 16 shl 20
        val successful = 200..299
        val redirectCodes = setOf(301, 302, 303, 307, 308)
    }
}
