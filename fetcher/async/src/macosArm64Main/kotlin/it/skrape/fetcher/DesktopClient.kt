package it.skrape.fetcher

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin

internal actual fun defaultFetch(followsRedirects: Boolean): suspend (Request) -> SkrapeResponse {
    val client = HttpClient(Darwin) {
        configureDesktopClient(followsRedirects)
        engine {
            configureSession {
                setURLCache(null)
                setURLCredentialStorage(null)
            }
        }
    }
    return client::fetchDesktop
}
