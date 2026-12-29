package it.skrape.browser.cdp

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit.MILLISECONDS
import kotlin.concurrent.thread

internal class CdpConnection(
    private val browser: Process,
    private val deadline: Deadline,
    val engineName: String,
    private val writer: ExecutorService = Executors.newSingleThreadExecutor { task ->
        Thread(task, "skrape-cdp-writer").apply { isDaemon = true }
    },
) : AutoCloseable {
    private val incoming = ArrayBlockingQueue<JsonObject>(64)

    @Volatile
    private var failure: Throwable? = null
    @Volatile
    var observing: Boolean = false
    private val reader = thread(isDaemon = true, name = "skrape-cdp-reader", block = ::receive)
    private var nextId = 0
    var onEvent: (JsonObject) -> Unit = {}

    // Resuming an intercepted request must not consume the reply to the pending navigation.
    fun send(method: String, params: JsonObject?, session: String?): Int {
        val id = ++nextId
        val message = buildJsonObject {
            put("id", id)
            put("method", method)
            if (params != null) put("params", params)
            if (session != null) put("sessionId", session)
        }
        deadline.remainingMillis()
        val send = writer.submit {
            val bytes = message.toString().encodeToByteArray()
            val pipe = browser.outputStream
            // Scheduling and serialization can consume the rest of the action budget.
            deadline.remainingMillis()
            pipe.write(bytes)
            // Only the NUL terminator makes the command executable by the browser.
            deadline.remainingMillis()
            pipe.write(0)
            pipe.flush()
        }
        try {
            send.get(deadline.remainingMillis(), MILLISECONDS)
        } catch (error: ExecutionException) {
            if (error.cause is BrowserTimeout) throw BrowserTimeout("$engineName CDP command timed out", error)
            throw BrowserFailure("Could not send $engineName CDP command $method", error)
        }
        return id
    }

    fun command(method: String, params: JsonObject? = null, session: String? = null): JsonObject {
        val id = send(method, params, session)
        while (true) {
            val reply = read()
            if (reply["id"]?.jsonPrimitive?.intOrNull == id) {
                val error = reply["error"]?.jsonObject
                if (error != null) throw BrowserFailure("$engineName CDP $method: " + error.text("message"))
                return reply.getValue("result").jsonObject
            }
            dispatch(reply)
        }
    }

    fun dispatchNextEvent() {
        dispatch(read())
    }

    private fun dispatch(message: JsonObject) {
        if ("error" in message) throw BrowserFailure("$engineName failed to resume an intercepted request")
        if ("method" in message) onEvent(message)
    }

    private fun read(): JsonObject {
        while (true) {
            incoming.poll(minOf(REPLY_POLL_MILLIS, deadline.remainingMillis()), MILLISECONDS)?.let { return it }
            failure?.let { throw BrowserFailure("Lost $engineName CDP connection", it) }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun receive() {
        try {
            browser.inputStream.buffered().use(::readFrames)
            failure = BrowserFailure("$engineName closed the CDP pipe")
        } catch (error: Exception) {
            failure = error
        }
    }

    private fun readFrames(input: InputStream) {
        val frame = ByteArrayOutputStream()
        while (true) {
            when (val byte = input.read()) {
                -1 -> return
                0 -> {
                    val message = Json.parseToJsonElement(frame.toString(Charsets.UTF_8)).jsonObject
                    if (message.isRelevant(observing)) incoming.put(message)
                    frame.reset()
                }
                else -> frame.write(byte)
            }
        }
    }

    override fun close() {
        writer.shutdownNow()
        reader.interrupt()
    }
}

private fun JsonObject.isRelevant(observing: Boolean): Boolean = when (text("method")) {
    "Page.frameNavigated", "Page.navigatedWithinDocument" -> observing
    "Network.requestWillBeSent", "Network.responseReceived", "Network.loadingFailed" -> {
        val data = getValue("params").jsonObject
        data.text("type") == "Document" || observing && data.isDataRequest()
    }
    "Runtime.bindingCalled", "Fetch.requestPaused", "Fetch.authRequired",
    "Page.lifecycleEvent", "Network.responseReceivedExtraInfo" -> true
    else -> "id" in this
}

internal fun JsonObject.isDataRequest(): Boolean = text("type") == "Fetch" || text("type") == "XHR"

internal fun JsonObject.text(name: String): String? = get(name)?.jsonPrimitive?.content

private const val REPLY_POLL_MILLIS = 50L
