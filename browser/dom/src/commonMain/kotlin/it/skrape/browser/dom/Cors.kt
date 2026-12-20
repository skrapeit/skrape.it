package it.skrape.browser.dom

import it.skrape.browser.protocol.Credentials
import it.skrape.browser.protocol.FetchOptions
import it.skrape.browser.protocol.RequestMode
import it.skrape.browser.protocol.ResourceRequest
import it.skrape.fetcher.Method
import it.skrape.fetcher.SkrapeResponse
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

private const val MAX_SAFE_VALUE = 128
private val headerToken = Regex("[A-Za-z0-9!#$%&'*+.^_`|~-]+")
private val safeResponseHeaders = setOf(
    "cache-control", "content-language", "content-length", "content-type", "expires", "last-modified", "pragma",
)

/** Filter in the parent, before any metadata reaches a page. Cookies are never script-readable here. */
internal fun DocumentResponse.visibleHeaders(credentials: Credentials): Map<String, String> {
    if (opaque) return emptyMap()
    // A malformed list invalidates the entire grant, including a wildcard.
    val exposed = response.tokens("Access-Control-Expose-Headers").orEmpty().map { it.lowercase() }.toSet()
    val all = !cors || "*" in exposed && credentials != Credentials.INCLUDE
    return buildMap {
        for ([key, values] in response.headers) {
            val name = key.lowercase()
            if (!headerToken.matches(name) || name == "set-cookie" || name == "set-cookie2") continue
            if (all || name in safeResponseHeaders || name in exposed) {
                fieldValue(values)?.let { put(name, it) }
            }
        }
    }
}

private fun fieldValue(values: List<String>): String? =
    values.joinToString(", ").replace('\t', ' ').takeIf { value -> value.all { it in ' '..'~' } }

private val simpleMethods = setOf("GET", "HEAD", "POST")
private val forbidden = setOf(
    "accept-charset", "accept-encoding", "access-control-request-headers", "access-control-request-method",
    "connection", "content-length", "cookie", "cookie2", "date", "dnt", "expect", "host", "keep-alive",
    "origin", "permissions-policy", "referer", "te", "trailer", "transfer-encoding", "upgrade", "user-agent",
    "via", "x-http-method", "x-http-method-override", "x-method-override",
)
private val languages = Regex("[A-Za-z0-9 *,.;=\\-]*")
private val range = Regex("bytes=([0-9]+)-([0-9]*)")
private val simpleTypes = setOf("application/x-www-form-urlencoded", "multipart/form-data", "text/plain")
private const val UNSAFE = "\"():<>?@[\\]{}"

private fun safeHeader(name: String, value: String): Boolean {
    if (value.length > MAX_SAFE_VALUE) return false
    return when (name) {
        "accept" -> value.none { it in UNSAFE }
        "accept-language", "content-language" -> languages.matches(value)
        "content-type" -> value.none { it in UNSAFE } && value.substringBefore(';').trim().lowercase() in simpleTypes
        "range" -> isSingleRange(value)
        else -> false
    }
}

private fun isSingleRange(value: String): Boolean {
    val [start, end] = range.matchEntire(value)?.destructured ?: return false
    val from = start.toLongOrNull()
    return from != null && (end.isEmpty() || (end.toLongOrNull() ?: -1) >= from)
}

/** Enforce the transport boundary again in the parent, independent of the page's JS implementation. */
internal fun ResourceRequest.options(policy: ResourcePolicy): FetchOptions? = when (policy) {
    ResourcePolicy.SAME_ORIGIN -> FetchOptions().takeIf { fetch.method == "GET" }
    ResourcePolicy.BROWSER -> fetch.takeIf { it == FetchOptions() }
    ResourcePolicy.BROWSER_WITH_REQUESTS -> pageOptions()
}

private fun ResourceRequest.pageOptions(): FetchOptions? {
    val opaque = mode == RequestMode.NO_CORS
    if (opaque && fetch.method !in simpleMethods) return null
    val allowed = fetch.headers.filter { [name, value] ->
        name !in forbidden && !name.startsWith("proxy-") && !name.startsWith("sec-") &&
            (!opaque || name != "range" && safeHeader(name, value))
    }
    return fetch.copy(headers = allowed)
}

private fun SkrapeResponse.tokens(header: String): List<String>? = headerValues(header)
    .flatMap { it.split(',') }
    .map { it.trim(' ', '\t') }
    .filter(String::isNotEmpty)
    .takeIf { it.all(headerToken::matches) }

/** Session-local only. Grants are keyed by URL, request origin and credentials mode. */
internal class Preflights {
    private data class Key(val url: String, val origin: String, val credentials: Boolean)
    private class Grant(val methods: Set<String>, val headers: Set<String>, val expiry: TimeMark) {
        fun covers(method: String, unsafe: List<String>, wildcard: Boolean): Boolean {
            val methodAllowed = method in simpleMethods || method in methods || wildcard && "*" in methods
            return methodAllowed && unsafe.all { name ->
                name in headers || wildcard && name != "authorization" && "*" in headers
            }
        }
    }

    private val cache = mutableMapOf<Key, Grant>()

    @Suppress("ReturnCount") // Same-origin, simple and cached requests each avoid network I/O.
    suspend fun permits(
        url: String,
        access: ResourceLoad,
        method: Method,
        send: suspend (Map<String, String>) -> SkrapeResponse,
    ): Boolean {
        val origin = access.origin ?: return true
        val unsafe = access.headers.filterNot { [name, value] -> safeHeader(name, value) }.keys.sorted()
        if (method.name in simpleMethods && unsafe.isEmpty()) return true
        val key = Key(url, origin, access.request.credentials == Credentials.INCLUDE)
        val cached = cache[key]
        fun Grant.permitsRequest() = covers(method.name, unsafe, wildcard = !key.credentials)
        if (cached != null && !cached.expiry.hasPassedNow() && cached.permitsRequest()) return true
        val response = send(buildMap {
            put("Origin", origin)
            put("Access-Control-Request-Method", method.name)
            if (unsafe.isNotEmpty()) put("Access-Control-Request-Headers", unsafe.joinToString(","))
        })
        if (response.status.code !in successful || !access.accepts(response)) return false
        val grant = response.grant() ?: return false
        if (!grant.permitsRequest()) return false
        if (!grant.expiry.hasPassedNow()) cache[key] = grant
        return true
    }

    private fun SkrapeResponse.grant(): Grant? {
        val methods = tokens("Access-Control-Allow-Methods")
        val headers = tokens("Access-Control-Allow-Headers")
        if (methods == null || headers == null) return null
        val maxAge = headerValues("Access-Control-Max-Age").singleOrNull()?.trim()?.toLongOrNull() ?: DEFAULT_AGE
        val expiry = TimeSource.Monotonic.markNow() + maxAge.coerceIn(0L, MAX_AGE).seconds
        return Grant(methods.toSet(), headers.map { it.lowercase() }.toSet(), expiry)
    }

    private companion object {
        const val DEFAULT_AGE = 5L
        const val MAX_AGE = 7200L
        val successful = 200..299
    }
}
