package it.skrape.browser.moli

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.cdp.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

internal interface CdpTransport {
    fun send(bytes: ByteArray, timeout: Int)
    /** A poll timeout is not a failed command. Each successful read must return an owned copy. */
    fun receive(timeout: Int): ByteArray?
    fun close()
    fun destroy()
}

internal suspend fun renderCdp(runtime: MoliRuntime, input: BrowserRequest, timeout: Int): BrowserSnapshot {
    val deadline = Deadline(timeout)
    val transport = runtime.openCdp()
    try {
        return withTimeoutOrNull(deadline.remainingMillis()) {
            coroutineScope {
                val session = EmbeddedSession(transport, deadline)
                val reader = launch {
                    while (isActive) session.poll()
                }
                try {
                    session.renderPage(input, deadline, Engine.EMBEDDED_MOLI)
                } finally {
                    reader.cancel()
                }
            }
        } ?: throw BrowserTimeout("Embedded Moli CDP timed out")
    } finally {
        // The reader has left receive() and copied the last borrowed slice.
        try {
            transport.close()
        } finally {
            transport.destroy()
        }
    }
}

private class EmbeddedSession(
    private val transport: CdpTransport,
    private val deadline: Deadline,
) : CdpSession() {
    private val incoming = Channel<JsonObject>(Channel.BUFFERED)

    override suspend fun write(message: JsonObject) {
        val budget = minOf(SEND_TIMEOUT_MS.toLong(), deadline.remainingMillis()).toInt()
        transport.send(message.toString().encodeToByteArray(), budget)
    }

    override suspend fun read(): JsonObject = incoming.receive()

    suspend fun poll() {
        val bytes = transport.receive(POLL_TIMEOUT_MS) ?: return
        val message = try {
            Json.parseToJsonElement(bytes.decodeToString()).jsonObject
        } catch (failure: IllegalArgumentException) {
            throw BrowserFailure("Invalid embedded CDP message", failure)
        }
        if (message.isRelevant()) incoming.send(message)
    }
}

private const val SEND_TIMEOUT_MS = 500
private const val POLL_TIMEOUT_MS = 100
