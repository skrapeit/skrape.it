package it.skrape.fetcher

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.request

/** HTTP fetcher using the default Ktor engine for the current target. */
public object AsyncFetcher : NonBlockingFetcher<Request> {
    private val redirectingFetch by lazy { defaultFetch(followsRedirects = true) }
    private val directFetch by lazy { defaultFetch(followsRedirects = false) }

    override val requestBuilder: Request get() = Request()

    override suspend fun fetch(request: Request): Result =
        if (request.followRedirects) redirectingFetch(request) else directFetch(request)

    /**
     * Use a caller-owned client. Configure redirects, timeout support, proxies and TLS on that client.
     * The fetcher does not close it.
     */
    public fun withClient(client: HttpClient): NonBlockingFetcher<Request> =
        object : NonBlockingFetcher<Request> {
            override val requestBuilder: Request get() = Request()
            override suspend fun fetch(request: Request): Result = client.fetch(request)
        }
}

internal expect fun defaultFetch(followsRedirects: Boolean): suspend (Request) -> Result

internal fun HttpClientConfig<*>.configureDefaultClient(followsRedirects: Boolean) {
    expectSuccess = false
    followRedirects = followsRedirects
    install(HttpTimeout)
}

internal suspend fun HttpClient.fetch(request: Request): Result =
    request(request.toHttpRequest()).toResult()
