package it.skrape.fetcher

import io.ktor.client.HttpClient

internal actual suspend fun HttpClient.fetch(request: Request): SkrapeResponse = readResponse(request)

internal actual fun defaultFetch(followsRedirects: Boolean): suspend (Request) -> SkrapeResponse {
    val client = HttpClient { configureDefaultClient(followsRedirects) }
    return client::fetch
}
