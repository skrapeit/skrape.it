@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package it.skrape.browser.dom

import it.skrape.browser.BrowserActions
import it.skrape.browser.BrowserStep
import it.skrape.browser.BrowserTimeout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okio.ByteString.Companion.toByteString
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicReference

private const val MAX_WORKER_BYTES = 32 * 1024 * 1024

/**
 * A companion executable for the current host. Supply the trusted SHA-256 from the matching
 * distribution independently of the executable bytes. Verifies and retains a private copy once.
 */
public class DomWorker(image: ByteArray, sha256: String) {
    internal val bytes: ByteArray

    init {
        require(image.size in 1..MAX_WORKER_BYTES) { "Invalid DOM worker size" }
        bytes = image.copyOf()
        requireBrowser(bytes.toByteString().sha256().hex() == sha256, "DOM worker checksum mismatch")
    }
}

/**
 * One offline document in a dedicated isolated [worker]. No network, cookies or automatic navigation.
 * Close with use. Navigation, failure or cancellation of an exchange invalidates the session.
 * At most 64 snapshots and 64 actions share the document budget, with five seconds per exchange.
 */
public class DomPageSession(
    private val worker: DomWorker,
    private val html: String,
    url: String = "https://inline.invalid/",
) : AutoCloseable {
    private val page = PageState(url)
    private val exchanges = Mutex()
    private val closed = AtomicBoolean(false)
    private val idle = AtomicReference<NativeWorkerPipe?>(null)

    /** Run only the supplied actions against the live document. A full navigation returns its destination. */
    public suspend fun snapshot(actions: BrowserActions.() -> Unit = {}): RenderedDocument =
        snapshot(Offline) { page.steps(actions) }

    @Suppress("InjectDispatcher")
    internal suspend fun snapshot(
        services: DocumentServices,
        buildSteps: () -> List<BrowserStep>,
    ): RenderedDocument = exchanges.withLock {
        check(!closed.load()) { "Page session is closed" }
        val steps = buildSteps()
        var completed = false
        try {
            val result = withTimeoutOrNull(exchangeTimeout) {
                withContext(Dispatchers.IO) {
                    check(!closed.load()) { "Page session is closed" }
                    val pipe = idle.exchange(null) ?: NativeWorkerPipe(worker.bytes, closed::load)
                    try {
                        pipe.exchange(coroutineContext) { page.snapshot(it, html, steps, services = services) }
                    } finally {
                        // Only the exchange owner may free the native handle while polling.
                        idle.store(pipe)
                        if (closed.load()) close()
                    }
                }
            } ?: throw BrowserTimeout("Page exchange timed out")
            completed = true
            result
        } finally {
            if (!completed || page.finished) close()
        }
    }

    /** Reap an idle worker now. An active exchange observes closure at the next I/O poll. */
    override fun close() {
        closed.store(true)
        idle.exchange(null)?.close()
    }
}
