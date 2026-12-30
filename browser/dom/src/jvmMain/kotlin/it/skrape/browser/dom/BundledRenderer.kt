package it.skrape.browser.dom

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserStep
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.IOException
import kotlin.time.TimeSource

/** Fixed limits for the bundled JVM renderer. The host chooses once, before the page is read. */
public enum class DomResourceProfile {
    /** 500 ms per evaluation and 64 MiB of QuickJS heap per document. */
    STANDARD,

    /** 1 s per evaluation and 96 MiB of QuickJS heap per document. */
    EXTENDED,
}

/** A bounded queue of single-use processes. No globals, cookies or pending jobs survive a call. */
public class BundledRenderer(
    private val profile: DomResourceProfile,
    parallelism: Int = 8,
) : ScriptRenderer {
    @JvmOverloads
    public constructor(parallelism: Int = 8) : this(DomResourceProfile.STANDARD, parallelism)

    private val permits = Semaphore(parallelism)

    override suspend fun render(
        url: String,
        html: String,
        steps: List<BrowserStep>,
        services: DocumentServices,
    ): RenderedDocument = render(url, html, steps, services, null)

    internal suspend fun render(
        url: String,
        html: String,
        steps: List<BrowserStep>,
        services: DocumentServices,
        capture: LayoutCapture?,
    ): RenderedDocument = withWorker(session = false) { pipe ->
        pipe.exchange(url, html, steps, services, capture)
    }

    @Suppress("InjectDispatcher")
    internal suspend fun withWorker(
        session: Boolean,
        timings: WorkerTimings? = null,
        render: suspend (WorkerProtocol) -> RenderedDocument,
    ): RenderedDocument = permits.withPermit {
        withContext(Dispatchers.IO) {
            val start = timings?.let { TimeSource.Monotonic.markNow() }
            val process = BundledWorker.start(profile, measure = timings != null)
            // Closing a pipe on the blocked reader is insufficient. Kill the writer on cancellation.
            val guard = launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
                try {
                    awaitCancellation()
                } finally {
                    if (process.isAlive) process.destroyForcibly()
                }
            }
            try {
                val pipe = jvmProtocol(process.inputStream, process.outputStream, session = session, timings = timings)
                if (timings != null) timings.launch += checkNotNull(start).elapsedNow()
                val result = render(pipe)
                if (!session) requireBrowser(process.waitFor() == 0, "Script renderer failed")
                result
            } catch (failure: IOException) {
                // A cancelled read can surface as EOF after the guard terminates the child.
                currentCoroutineContext().ensureActive()
                throw BrowserFailure("Script renderer communication failed", failure)
            } finally {
                guard.cancel()
                if (process.isAlive) process.destroyForcibly()
                process.waitFor()
                process.outputStream.close()
                process.inputStream.close()
            }
        }
    }
}
