package it.skrape.fetcher

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.plugins.api.SendingRequest
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.http.URLProtocol
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

// Match the maximum document size accepted by domBrowser before decoding text.
internal actual val responseByteLimit: Long? = 4L * 1024 * 1024

// Native engines can speak other protocols. Validate every send, including Ktor redirects.
private val httpOnly = createClientPlugin("SkrapeHttpOnly") {
    on(SendingRequest) { request, _ ->
        val protocol = request.url.protocol
        require(protocol == URLProtocol.HTTP || protocol == URLProtocol.HTTPS) { "Expected HTTP or HTTPS" }
    }
}

internal fun HttpClientConfig<*>.configureDesktopClient(followsRedirects: Boolean) {
    configureDefaultClient(followsRedirects)
    install(httpOnly)
}

internal suspend fun HttpClient.fetchDesktop(request: Request): SkrapeResponse = try {
    fetch(request)
} catch (error: IllegalStateException) {
    // Ktor Curl reports connection and TLS failures as IllegalStateException.
    if (error is CancellationException) throw error
    currentCoroutineContext().ensureActive()
    throw FetchException("HTTP transport failed", error)
}

internal actual suspend fun fetchViaProxy(request: Request, proxy: ProxyConfig): SkrapeResponse =
    throw UnsupportedOperationException("Configure the proxy on a supplied HTTP client on desktop Native")
