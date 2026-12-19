package it.skrape.browser.dom

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserStep
import it.skrape.browser.protocol.PreviewWire
import it.skrape.browser.protocol.WorkerWire
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream

/** Length-prefixed frames. Resource replies carry one type byte followed by UTF-8 or raw bytes. */
internal class WorkerProtocol(
    input: InputStream,
    output: OutputStream,
    private val session: Boolean = false,
    private val animationRead: String? = null,
) {
    private val source = DataInputStream(input.buffered())
    private val sink = DataOutputStream(output.buffered())
    private var remainingInput = 7 * 1024 * 1024
    private var started = false
    private var remainingOutput = WorkerWire.RESOURCE_BYTES

    suspend fun exchange(
        url: String,
        html: String,
        steps: List<BrowserStep>,
        services: DocumentServices,
        capture: LayoutCapture? = null,
    ): RenderedDocument {
        requireBrowser(steps.size <= MAX_ACTIONS, "Too many browser actions")
        val interactive = session && capture?.inert != true
        if (!started) {
            write(url, WorkerWire.URL_BYTES)
            write(html, WorkerWire.DOCUMENT_BYTES)
            if (interactive) {
                sink.writeInt(if (animationRead == null) WorkerWire.SESSION else WorkerWire.ANIMATED)
                if (animationRead != null) write(animationRead, WorkerWire.SCRIPT_BYTES)
            }
            started = true
        }
        if (capture?.inert == true) {
            sink.writeInt(WorkerWire.INERT)
        } else {
            if (capture != null) sink.writeInt(if (capture.preview) WorkerWire.PREVIEW else WorkerWire.INSPECT)
            sink.writeInt(steps.size)
            steps.forEach { write(it.script(), WorkerWire.SCRIPT_BYTES) }
        }
        return when (receive(services)) {
            "done" -> result(steps.size, capture, final = true)
            "frame" -> {
                requireBrowser(interactive, "Unexpected interactive frame")
                result(steps.size, capture, final = false)
            }
            else -> throw BrowserFailure("Unexpected animation tick")
        }
    }

    suspend fun animationFrame(elapsed: Int, services: DocumentServices): DomAnimationFrame {
        sink.writeInt(WorkerWire.TICK)
        sink.writeInt(elapsed)
        requireBrowser(receive(services) == "tick", "Expected animation tick")
        val payload = read(WorkerWire.TICK_BYTES)
        val flag = payload.firstOrNull()
        requireBrowser(flag == '0' || flag == '1', "Invalid animation tick")
        return DomAnimationFrame(payload.substring(1), flag == '1')
    }

    private suspend fun receive(services: DocumentServices): String {
        sink.flush()
        repeat(WorkerWire.REQUESTS + 1) {
            currentCoroutineContext().ensureActive()
            when (val operation = read(32)) {
                "done", "frame", "tick" -> return operation
                "failure" -> {
                    val detail = read()
                    throw BrowserFailure("Script failed: $detail", IllegalStateException(detail))
                }
                else -> respond(operation, services)
            }
        }
        throw BrowserFailure("Session message limit exceeded")
    }

    private suspend fun respond(operation: String, services: DocumentServices) {
        val payload = read()
        when (operation) {
            "get" -> sendResource(services, payload)
            "cookies" -> sendResponse(services.cookies())
            "setCookie" -> {
                services.setCookie(payload)
                sendResponse("")
            }
            else -> throw BrowserFailure("Invalid worker reply")
        }
        sink.flush()
    }

    private suspend fun sendResource(services: DocumentServices, url: String) {
        if (services !is ResourceServices) return sendTextResource(services.resource(url))
        val resource = services.loadResource(url)
        val bytes = resource?.binaryBody ?: return sendTextResource(resource?.response?.body)
        val wasm = resource.response.contentType.equals("application/wasm", ignoreCase = true)
        sendFrame(if (wasm) WorkerWire.WASM else WorkerWire.BINARY, bytes)
    }

    private fun sendTextResource(text: String?) {
        if (text == null) return sendResponse("")
        requireBrowser(text.length <= WorkerWire.DOCUMENT_BYTES, "Worker input exceeds limit")
        sendFrame(WorkerWire.TEXT, text.encodeToByteArray())
    }

    private fun sendFrame(kind: Char, bytes: ByteArray) {
        val size = bytes.size + 1
        requireBrowser(size <= minOf(remainingOutput, WorkerWire.DOCUMENT_BYTES + 1), "Worker input exceeds limit")
        sink.writeInt(size)
        sink.writeByte(kind.code)
        sink.write(bytes)
        remainingOutput -= size
    }

    private fun sendResponse(response: String) {
        remainingOutput -= write(response, minOf(remainingOutput, WorkerWire.DOCUMENT_BYTES + 1))
    }

    private fun result(count: Int, capture: LayoutCapture?, final: Boolean): RenderedDocument {
        val consumed = read().toIntOrNull() ?: throw BrowserFailure("Invalid step count")
        val destination = read().ifEmpty { null }
        val url = read()
        val html = read(WorkerWire.DOCUMENT_BYTES)
        val diagnostics = read(256 * 1024)
        val validCount = if (destination == null) consumed == count else consumed in 0..count
        requireBrowser(validCount, "Invalid step count")
        val document = RenderedDocument(
            html, url, destination?.let { ScriptNavigation(it, consumed) },
            diagnostics.lines().filter(String::isNotBlank),
        )
        capture?.accept(document, read(WorkerWire.LAYOUT_BYTES))
        if (capture?.preview == true) capture.details(read(PreviewWire.BYTES), read(PreviewWire.RESULT_BYTES))
        if (final) requireBrowser(source.read() == -1, "Trailing worker output")
        else requireBrowser(destination == null, "Interactive page already navigated")
        return document
    }

    private fun read(limit: Int = WorkerWire.URL_BYTES): String {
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
}
