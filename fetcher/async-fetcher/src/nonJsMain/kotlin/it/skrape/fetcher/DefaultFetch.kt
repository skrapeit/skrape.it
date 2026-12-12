package it.skrape.fetcher

import io.ktor.client.HttpClient

internal actual fun defaultFetch(followsRedirects: Boolean): suspend (Request) -> Result {
    val client = HttpClient { configureDefaultClient(followsRedirects) }
    return { client.fetch(it) }
}
