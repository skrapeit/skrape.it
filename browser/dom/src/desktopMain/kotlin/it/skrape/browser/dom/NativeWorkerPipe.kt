@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package it.skrape.browser.dom

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.dom.launcher.*
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

private const val END_OF_STREAM = -2
internal val exchangeTimeout = 5.seconds

/** One owner at a time, including teardown. Poll in short slices without altering the host's SIGPIPE handler. */
internal class NativeWorkerPipe(image: ByteArray, private val closed: () -> Boolean) : WorkerPipe, AutoCloseable {
    private val child = image.usePinned { dom_start(it.addressOf(0), image.size) }
        ?: throw BrowserFailure("Could not start isolated DOM worker")
    private val protocol = WorkerProtocol(this, session = true)
    private var ready = false
    private var context: CoroutineContext = EmptyCoroutineContext
    private var deadline = TimeSource.Monotonic.markNow()

    suspend fun exchange(
        scope: CoroutineContext,
        block: suspend (WorkerProtocol) -> RenderedDocument,
    ): RenderedDocument {
        context = scope
        deadline = TimeSource.Monotonic.markNow() + exchangeTimeout
        try {
            if (!ready) {
                awaitReady()
                dom_unlink(child)
                ready = true
            }
            return block(protocol).also { checkActive() }
        } finally {
            context = EmptyCoroutineContext
        }
    }

    private fun checkActive() {
        context.ensureActive()
        check(!closed()) { "Page session is closed" }
        if (deadline.hasPassedNow()) throw BrowserTimeout("Page exchange timed out")
    }

    private fun transfer(bytes: ByteArray, sending: Boolean): Boolean = bytes.usePinned { buffer ->
        var offset = 0
        while (offset < bytes.size) {
            checkActive()
            val n = dom_transfer(child, buffer.addressOf(offset), bytes.size - offset, if (sending) 1 else 0)
            if (n == END_OF_STREAM) return@usePinned false
            requireBrowser(n >= 0, "DOM worker communication failed")
            offset += n
        }
        true
    }

    override fun write(bytes: ByteArray) {
        requireBrowser(transfer(bytes, true), "DOM worker stopped reading")
    }

    override fun readFully(bytes: ByteArray) {
        requireBrowser(transfer(bytes, false), "Unexpected end of DOM worker reply")
    }

    override fun flush() = Unit

    override fun atEnd(): Boolean {
        if (transfer(ByteArray(1), false)) return false
        while (true) {
            checkActive()
            val status = dom_exit_status(child)
            if (status != 0) return status == 1
        }
    }

    override fun close() = dom_stop(child)
}
