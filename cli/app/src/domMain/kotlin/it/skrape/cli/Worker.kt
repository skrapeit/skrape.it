@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package it.skrape.cli

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.dom.DomPageSession
import it.skrape.browser.dom.DomWorker
import it.skrape.cli.image.*
import kotlinx.cinterop.*
import kotlinx.coroutines.*


internal actual val domPackaged = true

internal actual fun browser(): OfflineBrowser {
    val digest = checkNotNull(worker_hash()?.toKString())
    val layout = if (worker_embedded() == 1) "embedded" else "companion"
    fun unavailable(reason: String) = OfflineBrowser(reason, layout, digest)
    val image = ByteArray(worker_size())
    when (image.usePinned { worker_copy(it.addressOf(0)) }) {
        1 -> return unavailable("WORKER_MISSING")
        2 -> return unavailable("WORKER_MISMATCH")
    }
    val worker = try {
        DomWorker(image, digest)
    } catch (_: BrowserFailure) {
        return unavailable("WORKER_MISMATCH")
    }
    // Check isolation and the library protocol against inert data before accepting a page.
    val ready = worker.render("<p id='probe'>ready</p>", null)
    if (ready.html == null) return unavailable("ISOLATION_UNAVAILABLE")
    return OfflineBrowser("READY", layout, digest, worker::render)
}

private fun DomWorker.render(html: String, base: String?): Snapshot = runBlocking {
    watch_stop()
    val pending = async(Dispatchers.IO) {
        try {
            DomPageSession(this@render, html, base ?: "https://inline.invalid/").use { page ->
                val result = page.snapshot()
                when {
                    result.navigation != null || result.scriptErrors.isNotEmpty() -> Snapshot()
                    result.html.encodeToByteArray().size > DOCUMENT_BYTES -> Snapshot(error = "LIMIT_REACHED")
                    base == null && result.url.startsWith("https://inline.invalid/") -> Snapshot(result.html)
                    !result.url.isHttpUrl() || result.url.length > MAX_BASE_UNITS -> Snapshot()
                    else -> Snapshot(result.html, result.url)
                }
            }
        } catch (_: BrowserTimeout) {
            Snapshot()
        } catch (_: BrowserFailure) {
            Snapshot()
        } catch (_: IllegalArgumentException) {
            Snapshot()
        }
    }
    try {
        while (!pending.isCompleted && stop_signal() == 0) delay(5)
        if (stop_signal() != 0) {
            pending.cancelAndJoin()
            throw Interrupted(stop_signal())
        }
        pending.await()
    } finally {
        stop_watching()
    }
}
