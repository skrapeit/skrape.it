package it.skrape.fetcher

import io.ktor.http.HttpHeaders
import io.ktor.http.Url
import it.skrape.SkrapeItDsl
import it.skrape.fetcher.request.BodyBuilder
import it.skrape.fetcher.request.HeadersBuilder
import it.skrape.fetcher.request.UrlBuilder
import it.skrape.fetcher.request.buildHeaders
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@SkrapeItDsl
public data class Request(

    /**
     * Defines the http verb of the request.
     * Defaults to GET.
     * @see Method for all possible values.
     */
    var method: Method = Method.GET,

    /** The request URL. Use the URL builder to edit its existing components. */
    var url: String = UrlBuilder().toString(),

    var userAgent: String = "Mozilla/5.0 skrape.it",
    var headers: Map<String, String> = emptyMap(),
    var cookies: Map<String, String> = emptyMap(),
    /** A positive whole-millisecond duration. See [requestTimeoutMillis]. */
    var timeout: Duration = 5.seconds,
    var followRedirects: Boolean = true,
    var authentication: Authentication? = null,
    var body: String? = null,
    override var proxyConfig: ProxyConfig? = null,
) : ProxyRequest {
    override fun toString(): String =
        "Request(method=$method, timeout=$timeout, headers=${headers.size}, cookies=${cookies.size})"

    /** Edit an HTTP, HTTPS, FTP or file URL. For custom schemes, assign [url] directly. */
    public fun url(init: UrlBuilder.() -> Unit) {
        val formerUrl = Url(url)
        val rawQuery = url.substringBefore('#').substringAfter('?', missingDelimiterValue = "")
        url = UrlBuilder().apply {
            protocol = requireNotNull(UrlBuilder.Protocol.entries.find { it.value == formerUrl.protocol.name }) {
                "Unsupported URL scheme for the URL builder"
            }
            host = formerUrl.host
            port = formerUrl.specifiedPort.takeIf { it != 0 } ?: -1
            path = formerUrl.encodedPath
            fragment = formerUrl.encodedFragment.takeIf { '#' in this@Request.url }
            if (rawQuery.isNotEmpty() || formerUrl.trailingQuery) {
                encodedQuery = rawQuery
            }
        }.also(init).toString()
    }

    /** Adds to the current headers. The last value for a name wins, ignoring case. */
    public fun headers(init: HeadersBuilder.() -> Unit) {
        headers = buildHeaders(headers, init)
    }

    public fun body(init: BodyBuilder.() -> Unit) {
        val invokedBody = BodyBuilder().also(init)
        body = invokedBody.data
        headers { HttpHeaders.ContentType to invokedBody.contentType }
    }
}

public enum class Method {
    GET,
    POST,
    PUT,
    DELETE,
    PATCH,
    HEAD,
    OPTIONS
}

/**
 * Validate and convert [timeout] at an HTTP or browser engine boundary.
 * Only whole milliseconds from 1 to [Int.MAX_VALUE] fit every supported engine and the remote protocol.
 */
public fun requestTimeoutMillis(timeout: Duration): Int {
    val millis = timeout.inWholeMilliseconds
    require(millis in 1..Int.MAX_VALUE.toLong() && timeout == millis.milliseconds) {
        "Expected a timeout of 1 to ${Int.MAX_VALUE} whole milliseconds, got $timeout"
    }
    return millis.toInt()
}
