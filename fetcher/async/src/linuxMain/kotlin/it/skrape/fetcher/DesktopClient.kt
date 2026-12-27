package it.skrape.fetcher

import io.ktor.client.HttpClient
import io.ktor.client.engine.curl.Curl

internal actual fun defaultFetch(followsRedirects: Boolean): suspend (Request) -> SkrapeResponse = { request ->
    // A Curl 3.6.2 engine can surface a dropped request's failure on the next transfer.
    // Scope the engine to one operation, including its redirects, and never retry on failure.
    HttpClient(Curl) { configureDesktopClient(followsRedirects) }.use { client ->
        client.fetchDesktop(request)
    }
}
