@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package it.skrape.browser.dom

import io.ktor.http.Url
import it.skrape.browser.BrowserActions
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserStep
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.protocol.WorkerWire
import it.skrape.fetcher.Request
import it.skrape.fetcher.SkrapeResponse
import it.skrape.fetcher.requestTimeoutMillis
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicReference
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * One interactive Native session. Use with `use`. The first [snapshot] loads [url]. The host checks
 * [allowUrl] before each navigation, redirect and resource. Require same-origin URLs and restrict
 * egress in [fetch], a cancellable single-hop transport honoring the timeout and disabling redirects.
 * One private cookie jar and [timeout] cover the entire session, including idle time between calls.
 * Each exchange with a worker also has a five-second limit. At most eight documents, 64 actions
 * and 64 frames share a session. A full navigation can consume multiple frames in one call.
 * The final frame closes the session, as does a failed or cancelled exchange.
 *
 * @throws IllegalArgumentException if [timeout] is not a positive whole number of milliseconds.
 */
public class DomOnlineSession(
    private val worker: DomWorker,
    url: String,
    fetch: suspend (Request) -> SkrapeResponse,
    allowUrl: (String) -> Boolean,
    timeout: Duration = 20.seconds,
) : AutoCloseable {
    init {
        requestTimeoutMillis(timeout)
    }

    private val origin = address(url)
    private val deadline = TimeSource.Monotonic.markNow() + timeout
    private val session = NavigationSession(Request(url = url, timeout = timeout), fetch, allowUrl = {
        origin.sameOrigin(address(it)) && allowUrl(it)
    })
    private val exchanges = Mutex()
    private val closed = AtomicBoolean(false)
    private val current = AtomicReference<DomPageSession?>(null)
    private var services: DocumentServices = Offline
    private var remainingDocuments = 8
    private var remainingActions = WorkerWire.ACTIONS
    private var remainingFrames = WorkerWire.FRAMES

    /**
     * Run only new actions. A same-origin GET replaces the worker and consumes only confirmed steps.
     *
     * @throws IllegalStateException after closure.
     * @throws IllegalArgumentException if the remaining action budget is exceeded.
     * @throws BrowserTimeout if the session or exchange expires.
     * @throws it.skrape.browser.BrowserFailure on denied navigation, exhausted frames or worker failure.
     */
    public suspend fun snapshot(actions: BrowserActions.() -> Unit = {}): RenderedDocument = exchanges.withLock {
        check(!closed.load()) { "Online session is closed" }
        var completed = false
        try {
            val steps = BrowserRequest().also { it.actions(actions) }.steps
            require(steps.size <= remainingActions) { "Too many session actions" }
            remainingActions -= steps.size
            val remaining = -deadline.elapsedNow()
            if (!remaining.isPositive()) throw BrowserTimeout("Online session expired")
            val result = withBrowserDeadline(remaining) { advance(steps) }
            completed = true
            result
        } finally {
            if (!completed || remainingFrames == 0) close()
        }
    }

    private suspend fun advance(steps: List<BrowserStep>): RenderedDocument {
        var pending = steps
        var next: Url? = null
        while (true) {
            requireBrowser(remainingFrames > 0, "Session snapshot limit exceeded")
            remainingFrames--
            val page = current.load() ?: open(next)
            check(!closed.load()) { "Online session is closed" }
            val result = page.snapshot(services) { pending }
            val move = result.navigation ?: return result
            requireBrowser(result.scriptErrors.isEmpty(), "Page failed before navigation")
            requireBrowser(move.completedSteps in 0..pending.size, "Invalid action continuation")
            current.exchange(null)?.close()
            pending = pending.drop(move.completedSteps)
            next = address(move.destination)
        }
    }

    private suspend fun open(next: Url?): DomPageSession {
        requireBrowser(remainingDocuments > 0, "Document navigation limit exceeded")
        remainingDocuments--
        val document = session.navigate(next)
        val type = document.response.contentType?.substringBefore(';')?.trim()
        requireBrowser(type == null || type.equals("text/html", true), "Actions require HTML")
        services = session.services(document.url)
        val page = DomPageSession(worker, document.response.body, document.url.pageUrl())
        current.store(page)
        if (closed.load()) page.close()
        return page
    }

    /** Reap the current worker and invalidate the session. Cancel the caller to interrupt active HTTP. */
    override fun close() {
        closed.store(true)
        current.exchange(null)?.close()
    }
}
