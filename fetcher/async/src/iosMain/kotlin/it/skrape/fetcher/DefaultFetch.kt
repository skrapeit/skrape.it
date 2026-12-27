package it.skrape.fetcher

import io.ktor.client.HttpClient

internal actual val responseByteLimit: Long? = null

internal actual fun defaultFetch(followsRedirects: Boolean): suspend (Request) -> SkrapeResponse {
    val client = HttpClient { configureDefaultClient(followsRedirects) }
    return client::fetch
}
