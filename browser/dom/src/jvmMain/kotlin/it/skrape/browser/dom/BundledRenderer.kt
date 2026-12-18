package it.skrape.browser.dom

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserStep
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** A bounded queue of single-use processes. No globals, cookies or pending jobs survive a call. */
public class BundledRenderer(
    private val engine: ScriptEngine = ScriptEngine.QUICK_JS,
    parallelism: Int = 8,
) : ScriptRenderer {
    private val permits = Semaphore(parallelism)

    @Suppress("InjectDispatcher")
    override suspend fun render(
        url: String,
        html: String,
        steps: List<BrowserStep>,
        services: DocumentServices,
    ): RenderedDocument = permits.withPermit {
        withContext(Dispatchers.IO) {
            val process = BundledWorker.start(engine)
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
                val result = pipe.exchange(url, html, steps, services)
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

/** Length-prefixed UTF-8. Both sides enforce limits before allocating a frame. */
internal class WorkerProtocol(input: InputStream, output: OutputStream) {
    private val source = DataInputStream(input.buffered())
    private val sink = DataOutputStream(output.buffered())
    private var remainingInput = 7 * MIB
    private var remainingOutput = 12 * MIB

    suspend fun exchange(
        url: String,
        html: String,
        steps: List<BrowserStep>,
        services: DocumentServices,
    ): RenderedDocument {
        begin(url, html, steps)
        repeat(MAX_MESSAGES) {
            currentCoroutineContext().ensureActive()
            when (val operation = read(32)) {
                "done" -> return result(steps.size)
                "failure" -> {
                    val detail = read()
                    throw BrowserFailure("Script failed: $detail", IllegalStateException(detail))
                }
                else -> respond(operation, services)
            }
        }
        throw BrowserFailure("Session message limit exceeded")
    }

    private fun begin(url: String, html: String, steps: List<BrowserStep>) {
        requireBrowser(steps.size <= MAX_ACTIONS, "Too many browser actions")
        write(url, MAX_URL)
        write(html, MAX_DOCUMENT)
        sink.writeInt(steps.size)
        steps.forEach { write(it.script(), MAX_SCRIPT) }
        sink.flush()
    }

    private suspend fun respond(operation: String, services: DocumentServices) {
        val payload = read()
        val response = when (operation) {
            "get" -> services.resource(payload)?.let { "+$it" }.orEmpty()
            "cookies" -> services.cookies()
            "setCookie" -> {
                services.setCookie(payload)
                ""
            }
            else -> throw BrowserFailure("Invalid worker reply")
        }
        sendResponse(response)
    }

    private fun sendResponse(response: String) {
        remainingOutput -= write(response, minOf(remainingOutput, MAX_DOCUMENT + 1))
        sink.flush()
    }

    private fun result(count: Int): RenderedDocument {
        val consumed = read().toIntOrNull() ?: throw BrowserFailure("Invalid step count")
        val destination = read().ifEmpty { null }
        val url = read()
        val html = read(MAX_DOCUMENT)
        val diagnostics = read(256 * 1024)
        val validCount = if (destination == null) consumed == count else consumed in 1..count
        requireBrowser(validCount, "Invalid step count")
        requireBrowser(source.read() == -1, "Trailing worker output")
        return RenderedDocument(
            html, url, destination?.let { ScriptNavigation(it, consumed) },
            diagnostics.lines().filter(String::isNotBlank),
        )
    }

    private fun read(limit: Int = MAX_URL): String {
        val size = source.readInt()
        requireBrowser(size in 0..minOf(limit, remainingInput), "Invalid worker frame")
        remainingInput -= size
        return ByteArray(size).also(source::readFully).decodeToString(throwOnInvalidSequence = true)
    }

    private fun write(text: String, limit: Int): Int {
        requireBrowser(text.length <= limit, "Worker input exceeds limit")
        val bytes = text.encodeToByteArray()
        requireBrowser(bytes.size <= limit, "Worker input exceeds limit")
        sink.writeInt(bytes.size)
        sink.write(bytes)
        return bytes.size
    }

    private companion object {
        const val MIB = 1024 * 1024
        const val MAX_URL = 8192
        const val MAX_DOCUMENT = 4 * MIB
        const val MAX_SCRIPT = 16384
        const val MAX_MESSAGES = 257
    }
}
