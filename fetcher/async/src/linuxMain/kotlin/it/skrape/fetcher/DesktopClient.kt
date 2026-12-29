package it.skrape.fetcher

import io.ktor.client.HttpClient
import io.ktor.client.engine.curl.Curl
import io.ktor.client.engine.curl.CurlClientEngineConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal actual fun defaultFetch(followsRedirects: Boolean): suspend (Request) -> SkrapeResponse {
    val client = HttpClient(Curl) { configureDesktopClient(followsRedirects) }
    return client::fetch
}

internal actual suspend fun HttpClient.fetch(request: Request): SkrapeResponse = try {
    readResponse(request, DESKTOP_RESPONSE_BYTES)
} catch (error: IllegalStateException) {
    if (error is CancellationException || engine.config !is CurlClientEngineConfig || !error.isCurlFailure()) {
        throw error
    }
    currentCoroutineContext().ensureActive()
    throw FetchException("HTTP transport failed", error)
}

// Ktor Curl 3.6.3 uses a plain IllegalStateException for these transfers. Match only
// its specific diagnostics so caller plugins and programming errors still propagate.
private fun IllegalStateException.isCurlFailure(): Boolean {
    val detail = message ?: return false
    return detail.startsWith("TLS verification failed for request: CurlRequestData(") ||
        detail.startsWith("Connection failed for request: CurlRequestData(") ||
        detail.startsWith("Proxy handshake error for request: CurlRequestData(")
}
