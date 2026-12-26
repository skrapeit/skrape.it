package it.skrape.browser.moli

import it.skrape.browser.*
import it.skrape.fetcher.requestTimeoutMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/** Each handle belongs to exactly one render. No cookie store or page survives a render. */
internal interface MoliRuntime {
    fun createJob(): RenderJob
    fun openCdp(): CdpTransport
}

internal interface RenderJob {
    fun execute(url: String, css: String?, script: String?, timeout: Int): BrowserSnapshot
    fun cancel()
    fun destroy()
}

internal class EmbeddedMoli(
    private val runtime: MoliRuntime,
    private val dispatcher: CoroutineDispatcher,
) : BrowserBackend {
    override fun capabilities(steps: List<BrowserStep>): BrowserCapabilities = BrowserCapabilities(
        backend = "Embedded Moli",
        actions = BrowserAction.entries.toSet(),
        navigation = NavigationCapabilities(
            if (steps.usesFetch()) BrowserSupport.GUARANTEED else BrowserSupport.CONDITIONAL,
        ),
    )

    override suspend fun render(request: BrowserRequest): BrowserSnapshot {
        val input = request.snapshot()
        input.validate()
        capabilities(input.steps).validate(input)
        val timeout = requestTimeoutMillis(input.timeout)
        return withContext(dispatcher) {
            if (input.steps.usesFetch()) fetch(input, timeout) else renderCdp(runtime, input, timeout)
        }
    }

    private suspend fun fetch(input: BrowserRequest, timeout: Int): BrowserSnapshot {
        val selector = (input.steps.firstOrNull() as? BrowserStep.WaitFor)?.selector
        val script = (input.steps.lastOrNull() as? BrowserStep.JavaScript)?.source?.let {
            "(async () => {\n$it\n})()"
        }
        require(listOfNotNull(input.url, selector, script).none { '\u0000' in it }) {
            "Moli C strings cannot contain NUL"
        }
        val job = runtime.createJob()
        try {
            // Cancel concurrently with blocking native I/O, then join before releasing borrowed data.
            return coroutineScope {
                val worker = async { job.execute(input.url, selector, script, timeout) }
                try {
                    worker.await()
                } catch (cancelled: CancellationException) {
                    job.cancel()
                    throw cancelled
                }
            }
        } finally {
            job.destroy()
        }
    }
}

internal const val ABI_VERSION = 2
internal const val MOLI_TIMEOUT = 4
private const val MOLI_CANCELLED = 3

internal fun checkMoli(code: Int, message: String) {
    if (code == 0) return
    throw when (code) {
        MOLI_CANCELLED -> CancellationException(message)
        MOLI_TIMEOUT -> BrowserTimeout(message)
        else -> BrowserFailure("Moli error $code: $message")
    }
}

// HTTP field values are byte strings, unlike the UTF-8 URL, HTML and field names.
internal fun ByteArray.headerValue(): String = buildString(size) {
    for (byte in this@headerValue) append(byte.toUByte().toInt().toChar())
}
