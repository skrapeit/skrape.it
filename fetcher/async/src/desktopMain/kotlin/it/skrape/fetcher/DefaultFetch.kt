package it.skrape.fetcher

import io.ktor.client.HttpClientConfig
import io.ktor.client.plugins.api.SendingRequest
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.http.HttpHeaders
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import io.ktor.util.AttributeKey

// Match the maximum document size accepted by domBrowser before decoding text.
internal const val DESKTOP_RESPONSE_BYTES: Long = 4L * 1024 * 1024

// Native engines can speak other protocols. Validate every send, including Ktor redirects.
private val httpOnly = createClientPlugin("SkrapeHttpOnly") {
    val origin = AttributeKey<Url>("skrape.origin")
    on(SendingRequest) { request, _ ->
        val target = request.url.build()
        require(target.protocol == URLProtocol.HTTP || target.protocol == URLProtocol.HTTPS) {
            "Expected HTTP or HTTPS"
        }
        val initial = request.attributes.computeIfAbsent(origin) { target }
        if (target.host != initial.host || target.port != initial.port || target.protocol != initial.protocol) {
            request.headers.remove(HttpHeaders.Authorization)
            request.headers.remove(HttpHeaders.ProxyAuthorization)
            request.headers.remove(HttpHeaders.Cookie)
        }
    }
}

internal fun HttpClientConfig<*>.configureDesktopClient(followsRedirects: Boolean) {
    configureDefaultClient(followsRedirects)
    install(httpOnly)
}

internal actual suspend fun fetchViaProxy(request: Request, proxy: ProxyConfig): SkrapeResponse =
    throw UnsupportedOperationException("Configure the proxy on a supplied HTTP client on desktop Native")
