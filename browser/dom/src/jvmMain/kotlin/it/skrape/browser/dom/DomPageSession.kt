package it.skrape.browser.dom

import it.skrape.browser.BrowserActions
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserStep
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.protocol.WorkerWire
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import kotlin.time.Duration.Companion.seconds

/**
 * One offline HTML document in a dedicated isolated native worker. Use [snapshot] to run
 * actions on the same DOM and JavaScript realm. No network, cookies or automatic navigation.
 * A navigation result, failed exchange or cancellation during an exchange ends the session.
 * Close with `use` to release the process even if the page is idle.
 *
 * At most 64 snapshots and 64 actions share the document's resource limits. Each exchange
 * has a five-second deadline. Timers advance during actions, never while waiting for input.
 */
public class DomPageSession(
    private val html: String,
    url: String = "https://inline.invalid/",
) : AutoCloseable {
    private val origin = address(url)
    private val exchanges = Mutex()
    private var worker: Process? = null
    private var closed = false
    private var protocol: WorkerProtocol? = null
    private var actionsLeft = WorkerWire.ACTIONS
    private var framesLeft = WorkerWire.FRAMES

    /** Evaluate only the newly supplied actions, in order. Script diagnostics accumulate per document. */
    public suspend fun snapshot(actions: BrowserActions.() -> Unit = {}): RenderedDocument = run(actions, null)

    /** Apply new actions and measure the resulting live document without injecting a script or attributes. */
    public suspend fun inspect(actions: BrowserActions.() -> Unit = {}): DomLayout {
        val capture = LayoutCapture()
        run(actions, capture)
        return capture.layout
    }

    /**
     * Apply [actions] and return computed styles, visible text and geometry for this frame.
     * An optional trusted JavaScript expression [read] runs as the last action. Its synchronous
     * string result is page-controlled and may contain sensitive data. It shares the action,
     * script and output budgets. Omit it for a read-only measurement after [actions].
     */
    public suspend fun preview(read: String? = null, actions: BrowserActions.() -> Unit = {}): DomPreview {
        val capture = LayoutCapture(preview = true, readResult = read != null)
        run({
            actions()
            if (read != null) javascript("bridge('previewResult',0,String((\n$read\n)),'')")
        }, capture)
        return capture.preview()
    }

    public companion object {
        /** Measure static HTML in an isolated worker. No scripts run and no resources are loaded. */
        public suspend fun measureHtml(html: String): DomLayout = DomPageSession(html).use { page ->
            val capture = LayoutCapture(inert = true)
            page.run({}, capture)
            capture.layout
        }
    }

    @Suppress("InjectDispatcher")
    private suspend fun run(actions: BrowserActions.() -> Unit, capture: LayoutCapture?): RenderedDocument {
        return exchanges.withLock {
            checkOpen()
            val steps = BrowserRequest().also { it.actions(actions) }.steps
            require(steps.size <= actionsLeft) { "Too many page actions" }
            actionsLeft -= steps.size
            var keepOpen = false
            try {
                val result = withTimeoutOrNull(5.seconds) {
                    withContext(Dispatchers.IO) { exchange(steps, capture) }
                } ?: throw BrowserTimeout("Page exchange timed out")
                requireBrowser(origin.sameOrigin(address(result.url)), "Invalid history origin")
                framesLeft--
                keepOpen = result.navigation == null && framesLeft > 0
                result
            } finally {
                if (!keepOpen) close()
            }
        }
    }

    @Suppress("InjectDispatcher")
    private suspend fun exchange(steps: List<BrowserStep>, capture: LayoutCapture?): RenderedDocument = coroutineScope {
        val pipe = connection()
        val request = coroutineContext
        // A pipe read blocks the IO thread. Kill the writer if the caller cancels or times out.
        val guard = launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                if (!request.isActive) close()
            }
        }
        try {
            pipe.exchange(origin.pageUrl(), html, steps, Offline, capture)
        } catch (failure: IOException) {
            currentCoroutineContext().ensureActive()
            throw BrowserFailure("Page worker communication failed", failure)
        } finally {
            guard.cancel()
        }
    }

    @Synchronized
    private fun checkOpen() = check(!closed) { "Page session is closed" }

    @Synchronized
    private fun connection(): WorkerProtocol {
        checkOpen()
        protocol?.let { return it }
        val process = BundledWorker.start()
        worker = process
        return WorkerProtocol(process.inputStream, process.outputStream, session = true).also { protocol = it }
    }

    @Synchronized
    override fun close() {
        closed = true
        worker?.destroyForcibly()
        worker = null
        protocol = null
    }

    private object Offline : DocumentServices {
        override suspend fun resource(url: String): String? = null
        override fun cookies(): String = ""
        override fun setCookie(value: String) = Unit
    }
}
