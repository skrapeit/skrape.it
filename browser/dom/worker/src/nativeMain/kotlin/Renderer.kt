package it.skrape.script.host

import it.skrape.browser.protocol.WorkerWire
import it.skrape.script.port.Resource
import it.skrape.script.runtime.*
import kotlin.system.exitProcess

private fun number(limit: Int): Int {
    val n = readBytes(4).fold(0) { sum, byte -> (sum shl 8) or (byte.toInt() and 255) }
    require(n in 0..limit)
    return n
}

private fun field(limit: Int) = readBytes(number(limit)).decodeToString(throwOnInvalidSequence = true)

private fun address() = validatedAddress(field(WorkerWire.URL_BYTES))

private fun reply(fields: List<String>) {
    val data = fields.map { it.encodeToByteArray() }
    require(data.sumOf { it.size + 4 } <= WorkerWire.DOCUMENT_BYTES)
    for (bytes in data) {
        sendBytes(ByteArray(4) { (bytes.size ushr (24 - it * 8)).toByte() })
        sendBytes(bytes)
    }
}

// Parent owns all I/O. Only bounded requests can cross the pipe, never a socket.
private class ParentSession : ResourceLoader {
    private var bytesLeft = WorkerWire.RESOURCE_BYTES
    private var messages = WorkerWire.REQUESTS

    fun exchange(kind: String, payload: String): String =
        receive(kind, payload).decodeToString(throwOnInvalidSequence = true)

    private fun receive(kind: String, payload: String): ByteArray {
        require(--messages >= 0 && payload.length <= WorkerWire.URL_BYTES)
        reply(listOf(kind, payload))
        val size = number(minOf(bytesLeft, WorkerWire.DOCUMENT_BYTES + 1))
        bytesLeft -= size
        return readBytes(size)
    }

    override fun get(absoluteUrl: String): Resource? {
        val frame = receive("get", absoluteUrl)
        return when (frame.firstOrNull()?.toInt()?.toChar()) {
            null -> null
            WorkerWire.TEXT -> Resource.Text(frame.decodeToString(startIndex = 1, throwOnInvalidSequence = true))
            WorkerWire.WASM, WorkerWire.BINARY -> Resource.Binary(frame)
            else -> error("Unknown resource type")
        }
    }
}

private fun render(): List<String> {
    val url = address()
    val html = field(WorkerWire.DOCUMENT_BYTES)
    val steps = List(number(WorkerWire.ACTIONS)) { field(WorkerWire.SCRIPT_BYTES) }
    val session = ParentSession()
    return renderPage(url, html, steps, QuickJs, session, session::exchange)
}

fun main() {
    isolate()
    try {
        val fields = try {
            render()
        } catch (_: QuotaExceeded) {
            exitProcess(42)
        } catch (failure: Exception) {
            listOf("failure", failure.message.orEmpty().take(1024))
        }
        reply(fields)
    } catch (_: Exception) {
        exitProcess(43)
    }
}
