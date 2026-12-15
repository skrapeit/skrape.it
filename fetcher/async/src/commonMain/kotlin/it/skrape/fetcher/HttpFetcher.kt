package it.skrape.fetcher

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.request

/** Suspending HTTP fetcher using the default Ktor engine for the current target. */
public object HttpFetcher : Fetcher<Request> {
    private val redirectingFetch by lazy { defaultFetch(followsRedirects = true) }
    private val directFetch by lazy { defaultFetch(followsRedirects = false) }

    override val requestBuilder: Request get() = Request()

    override suspend fun fetch(request: Request): SkrapeResponse =
        if (request.followRedirects) redirectingFetch(request) else directFetch(request)

    /**
     * Use a caller-owned client. Configure redirects, timeout support, proxies and TLS on that client.
     * The fetcher does not close it.
     */
    public fun withClient(client: HttpClient): Fetcher<Request> =
        object : Fetcher<Request> {
            override val requestBuilder: Request get() = Request()
            override suspend fun fetch(request: Request): SkrapeResponse = client.fetch(request)
        }
}

internal expect fun defaultFetch(followsRedirects: Boolean): suspend (Request) -> SkrapeResponse

internal fun HttpClientConfig<*>.configureDefaultClient(followsRedirects: Boolean) {
    expectSuccess = false
    followRedirects = followsRedirects
    install(HttpTimeout)
}

internal suspend fun HttpClient.fetch(request: Request): SkrapeResponse =
    request(request.toHttpRequest()).toSkrapeResponse()
