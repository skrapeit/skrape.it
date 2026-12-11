package it.skrape.fetcher

import io.ktor.http.Url
import io.ktor.http.HttpHeaders
import it.skrape.SkrapeItDsl
import it.skrape.fetcher.request.BodyBuilder
import it.skrape.fetcher.request.UrlBuilder

@SkrapeItDsl
public data class Request(

    /**
     * Defines the http verb of the request.
     * Defaults to GET.
     * @see Method for all possible values.
     */
    var method: Method = Method.GET,

    /**
     * Defines the URL the request is made against.
     * Defaults to "http://localhost:8080/".
     * If you set this parameter other url-specific parameters (protocol, host, port, path, queryParam)
     * will have no effect.
     */
    var url: String = UrlBuilder().toString(),

    var userAgent: String = "Mozilla/5.0 skrape.it",
    var headers: Map<String, String> = emptyMap(),
    var cookies: Map<String, String> = emptyMap(),
    var timeout: Int = 5000,
    var followRedirects: Boolean = true,
    var authentication: Authentication? = null,
    var body: String? = null,
) {
    public fun url(init: UrlBuilder.() -> Unit) {
        val formerUrl = Url(url)
        val rawQuery = url.substringBefore('#').substringAfter('?', missingDelimiterValue = "")
        url = UrlBuilder().apply {
            protocol = protocol.findOrDefault(formerUrl.protocol.name)
            host = formerUrl.host
            port = formerUrl.specifiedPort.takeIf { it != 0 } ?: -1
            path = formerUrl.encodedPath
            fragment = formerUrl.encodedFragment.takeIf { it.isNotEmpty() }
            if (rawQuery.isNotEmpty() || formerUrl.trailingQuery) {
                queryParam { +rawQuery }
            }
        }.also(init).toString()
    }

    public fun body(init: BodyBuilder.() -> Unit) {
        val invokedBody = BodyBuilder().also(init)
        body = invokedBody.data
        headers = headers.filterKeys { !it.equals(HttpHeaders.ContentType, ignoreCase = true) } +
            (HttpHeaders.ContentType to invokedBody.contentType)
    }
}

public enum class Method {
    GET,
    POST,
    PUT,
    DELETE,
    PATCH,
    HEAD
}
