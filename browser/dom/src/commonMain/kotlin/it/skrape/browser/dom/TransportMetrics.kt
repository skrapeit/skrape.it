package it.skrape.browser.dom

import it.skrape.fetcher.Request
import it.skrape.fetcher.SkrapeResponse
import kotlin.time.Duration
import kotlin.time.TimeSource

/** One sequential session. Reuse the same byte count as the session quota, including binary responses. */
internal class TransportMetrics : RenderCapture {
    var requests = 0
        private set
    var requestBytes = 0L
        private set
    var responseBytes = 0L
    var elapsed = Duration.ZERO
        private set

    suspend fun measure(request: Request, fetch: suspend (Request) -> SkrapeResponse): SkrapeResponse {
        requests++
        requestBytes += request.body?.encodeToByteArray()?.size ?: 0
        val start = TimeSource.Monotonic.markNow()
        val response = fetch(request)
        elapsed += start.elapsedNow()
        return response
    }
}
