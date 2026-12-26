package it.skrape.fetcher

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.request
import it.skrape.SkrapeException
import it.skrape.SkrapeTimeoutException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.io.IOException

/** An HTTP transport failed. HTTP status codes remain part of [SkrapeResponse]. */
public class FetchException(message: String, cause: Throwable) : SkrapeException(message, cause)

/**
 * Suspending HTTP fetcher using the default Ktor engine for the current target.
 * Responses of type `application/wasm` or `application/octet-stream` retain their bytes in
 * [SkrapeResponse.binaryBody]. Other responses use the declared text encoding as before.
 * A missing, blank or unparsable Content-Type yields a null [SkrapeResponse.contentType]
 * and UTF-8 text. [SkrapeResponse.header] still exposes the received header.
 * JVM and Android route [Request.proxyConfig] through OkHttp. JS and iOS reject request proxies.
 */
public object HttpFetcher : Fetcher<Request> {
    private val redirectingFetch by lazy { defaultFetch(followsRedirects = true) }
    private val directFetch by lazy { defaultFetch(followsRedirects = false) }

    override val requestBuilder: Request get() = Request()

    override suspend fun fetch(request: Request): SkrapeResponse = transport {
        request.proxyConfig?.let { return@transport fetchViaProxy(request, it) }
        if (request.followRedirects) redirectingFetch(request) else directFetch(request)
    }

    /**
     * Use a caller-owned client. Configure redirects, timeout support, proxies and TLS on that client.
     * The fetcher rejects request-level proxy overrides and leaves the client open.
     */
    public fun withClient(client: HttpClient): Fetcher<Request> =
        object : Fetcher<Request> {
            override val requestBuilder: Request get() = Request()
            override suspend fun fetch(request: Request): SkrapeResponse = transport {
                require(request.proxyConfig == null) { "Configure the proxy on the supplied HTTP client" }
                client.fetch(request)
            }
        }
}

internal expect fun defaultFetch(followsRedirects: Boolean): suspend (Request) -> SkrapeResponse

internal expect suspend fun fetchViaProxy(request: Request, proxy: ProxyConfig): SkrapeResponse

internal fun HttpClientConfig<*>.configureDefaultClient(followsRedirects: Boolean) {
    expectSuccess = false
    followRedirects = followsRedirects
    install(HttpTimeout)
}

internal suspend fun HttpClient.fetch(request: Request): SkrapeResponse =
    request(request.toHttpRequest()).toSkrapeResponse()

private suspend inline fun transport(block: () -> SkrapeResponse): SkrapeResponse = try {
    block()
} catch (error: IOException) {
    currentCoroutineContext().ensureActive()
    throw when (error) {
        is HttpRequestTimeoutException, is ConnectTimeoutException, is SocketTimeoutException ->
            SkrapeTimeoutException("HTTP request timed out", error)
        else -> FetchException("HTTP transport failed", error)
    }
}
