package it.skrape.fetcher

import io.ktor.client.HttpClient
import io.ktor.client.engine.js.Js
import io.ktor.client.fetch.AbortSignal
import io.ktor.client.fetchOptions
import io.ktor.client.request.request
import io.ktor.client.statement.request
import io.ktor.http.Url

internal actual suspend fun fetchViaProxy(request: Request, proxy: ProxyConfig): SkrapeResponse =
    throw UnsupportedOperationException("The JavaScript fetcher cannot select a request proxy")

internal actual suspend fun HttpClient.fetch(request: Request): SkrapeResponse = readResponse(request)

internal actual fun defaultFetch(followsRedirects: Boolean): suspend (Request) -> SkrapeResponse {
    val calls = FetchCalls()
    val client = HttpClient(Js) {
        configureDefaultClient(followsRedirects)
        engine {
            val executeFetch = fetch
            fetch = { url, options ->
                val call = options?.signal?.let(calls::get)
                executeFetch(url, options).then { response ->
                    call?.responseUrl = response.url
                    response
                }
            }
        }
    }

    return { request ->
        val call = FetchCall()
        val builder = request.toHttpRequest().apply {
            // Ktor gives each call a signal and keeps it when copying Fetch options on Node.
            fetchOptions { signal?.let { calls.set(it, call) } }
        }
        val response = client.request(builder)
        val url = call.responseUrl.takeIf { it.isNotEmpty() }?.let(::Url) ?: response.request.url
        response.toSkrapeResponse(url)
    }
}

private class FetchCall(var responseUrl: String = "")

@JsName("WeakMap")
private external class FetchCalls {
    fun get(signal: AbortSignal): FetchCall?
    fun set(signal: AbortSignal, call: FetchCall)
}
