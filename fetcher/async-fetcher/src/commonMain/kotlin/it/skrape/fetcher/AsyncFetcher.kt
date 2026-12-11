package it.skrape.fetcher

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.request

/** HTTP fetcher using the default Ktor engine for the current target. */
public object AsyncFetcher : NonBlockingFetcher<Request> {
    private val redirectingClient: HttpClient by lazy { defaultClient(followsRedirects = true) }
    private val directClient: HttpClient by lazy { defaultClient(followsRedirects = false) }

    override val requestBuilder: Request get() = Request()

    override suspend fun fetch(request: Request): Result =
        if (request.followRedirects) redirectingClient.fetch(request) else directClient.fetch(request)

    /**
     * Use a caller-owned client. Configure redirects, timeout support, proxies and TLS on that client.
     * The fetcher does not close it.
     */
    public fun withClient(client: HttpClient): NonBlockingFetcher<Request> =
        object : NonBlockingFetcher<Request> {
            override val requestBuilder: Request get() = Request()
            override suspend fun fetch(request: Request): Result = client.fetch(request)
        }

    private fun defaultClient(followsRedirects: Boolean): HttpClient = HttpClient {
        expectSuccess = false
        followRedirects = followsRedirects
        install(HttpTimeout)
    }

    private suspend fun HttpClient.fetch(request: Request): Result =
        request(request.toHttpRequest()).toResult()
}
