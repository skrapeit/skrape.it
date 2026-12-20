package it.skrape.browser.dom

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserStep
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.IOException

/** A bounded queue of single-use processes. No globals, cookies or pending jobs survive a call. */
public class BundledRenderer(
    parallelism: Int = 8,
) : ScriptRenderer {
    private val permits = Semaphore(parallelism)

    override suspend fun render(
        url: String,
        html: String,
        steps: List<BrowserStep>,
        services: DocumentServices,
    ): RenderedDocument = render(url, html, steps, services, null)

    @Suppress("InjectDispatcher")
    internal suspend fun render(
        url: String,
        html: String,
        steps: List<BrowserStep>,
        services: DocumentServices,
        capture: LayoutCapture?,
    ): RenderedDocument = permits.withPermit {
        withContext(Dispatchers.IO) {
            val process = BundledWorker.start()
            // Closing a pipe on the blocked reader is insufficient. Kill the writer on cancellation.
            val guard = launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
                try {
                    awaitCancellation()
                } finally {
                    if (process.isAlive) process.destroyForcibly()
                }
            }
            try {
                val pipe = WorkerProtocol(process.inputStream, process.outputStream)
                val result = pipe.exchange(url, html, steps, services, capture)
                requireBrowser(process.waitFor() == 0, "Script renderer failed")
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
