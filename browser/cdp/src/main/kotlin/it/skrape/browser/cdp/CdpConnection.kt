package it.skrape.browser.cdp

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit.MILLISECONDS
import kotlin.concurrent.thread
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

internal class CdpConnection(
    private val browser: Process,
    private val deadline: Deadline,
) : CdpSession(), AutoCloseable {
    private val incoming = ArrayBlockingQueue<JsonObject>(64)
    private val writer = Executors.newSingleThreadExecutor { task ->
        Thread(task, "skrape-cdp-writer").apply { isDaemon = true }
    }

    @Volatile
    private var failure: Throwable? = null
    private val reader = thread(isDaemon = true, name = "skrape-cdp-reader", block = ::receive)

    override suspend fun intercept(request: BrowserRequest, session: String, origin: String?) {
        val navigation = onEvent
        val interception = CdpInterception(request, session, this, origin)
        onEvent = { event ->
            navigation(event)
            interception.receive(event)
        }
        interception.enable()
    }

    override suspend fun write(message: JsonObject) {
        val send = writer.submit {
            browser.outputStream.write(message.toString().encodeToByteArray())
            browser.outputStream.write(0)
            browser.outputStream.flush()
        }
        try {
            runInterruptible { send.get(deadline.remainingMillis(), MILLISECONDS) }
        } catch (error: ExecutionException) {
            throw BrowserFailure("Could not send CDP command ${message.text("method")}", error)
        }
    }

    override suspend fun read(): JsonObject = runInterruptible { readMessage() }

    private fun readMessage(): JsonObject {
        while (true) {
            incoming.poll(minOf(REPLY_POLL_MILLIS, deadline.remainingMillis()), MILLISECONDS)?.let { return it }
            failure?.let { throw BrowserFailure("Lost CDP connection", it) }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun receive() {
        try {
            browser.inputStream.buffered().use(::readFrames)
            failure = BrowserFailure("Browser closed the CDP pipe")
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
                    if (message.isRelevant()) incoming.put(message)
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

private const val REPLY_POLL_MILLIS = 50L
