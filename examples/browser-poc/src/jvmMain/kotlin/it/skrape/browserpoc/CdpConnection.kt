package it.skrape.browserpoc

import java.net.URI
import java.net.http.HttpClient
import java.net.http.WebSocket
import java.time.Duration
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

internal class CdpConnection(
    uri: URI,
    private val deadline: Deadline,
) : AutoCloseable, WebSocket.Listener {
    private val incoming = LinkedBlockingQueue<JsonObject>()
    private val events = ArrayDeque<JsonObject>()
    private val fragments = StringBuilder()
    private var nextId = 0

    @Volatile
    private var failure: Throwable? = null

    private val socket = HttpClient.newHttpClient().newWebSocketBuilder()
        .connectTimeout(Duration.ofMillis(deadline.remainingMillis().toLong()))
        .buildAsync(uri, this).get(deadline.remainingMillis().toLong(), TimeUnit.MILLISECONDS)

    fun command(method: String, params: JsonObject? = null, session: String? = null): JsonObject {
        val id = ++nextId
        val message = buildJsonObject {
            put("id", id)
            put("method", method)
            if (params != null) put("params", params)
            if (session != null) put("sessionId", session)
        }
        socket.sendText(message.toString(), true).get(deadline.remainingMillis().toLong(), TimeUnit.MILLISECONDS)
        while (true) {
            val reply = read()
            if (reply["id"]?.jsonPrimitive?.intOrNull == id) {
                val error = reply["error"]?.jsonObject
                check(error == null) { "$method: " + error?.text("message") }
                return reply.getValue("result").jsonObject
            }
            events.addLast(reply)
        }
    }

    fun nextEvent(): JsonObject = events.removeFirstOrNull() ?: read()

    override fun onOpen(webSocket: WebSocket) {
        webSocket.request(1)
    }

    override fun onText(webSocket: WebSocket, data: CharSequence, last: Boolean): java.util.concurrent.CompletionStage<*>? {
        fragments.append(data)
        if (last) {
            val message = Json.parseToJsonElement(fragments.toString()).jsonObject
            fragments.setLength(0)
            val method = message.text("method")
            val documentResponse = method == "Network.responseReceived" &&
                message.getValue("params").jsonObject.text("type") == "Document"
            if ("id" in message || documentResponse ||
                method == "Page.lifecycleEvent" || method == "Network.responseReceivedExtraInfo"
            ) {
                incoming.add(message)
            }
        }
        webSocket.request(1)
        return null
    }

    override fun onClose(webSocket: WebSocket, statusCode: Int, reason: String): java.util.concurrent.CompletionStage<*>? {
        failure = IllegalStateException("Chromium closed CDP ($statusCode): $reason")
        return null
    }

    override fun onError(webSocket: WebSocket, error: Throwable) {
        failure = error
    }

    override fun close() = socket.abort()

    private fun read(): JsonObject {
        while (true) {
            failure?.let { throw IllegalStateException("Lost Chromium CDP connection", it) }
            incoming.poll(minOf(50, deadline.remainingMillis()).toLong(), TimeUnit.MILLISECONDS)?.let { return it }
        }
    }
}

internal fun JsonObject.text(name: String): String? = get(name)?.jsonPrimitive?.content
