@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package it.skrape.cli

import it.skrape.cli.image.live_ready
import kotlinx.cinterop.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.CoroutineContext
import kotlinx.serialization.json.*
import platform.posix.*

/** One bounded stdio connection. Discovery and malformed input never extend a deadline. */
internal class SessionStream(
    private val context: CoroutineContext,
    private val mode: ChannelMode,
    private val budget: SessionBudget,
    private val network: Boolean,
    private val names: Set<String> = emptySet(),
) {
    private val reader = FrameReader()
    private val connection = Connection()
    private var id: JsonPrimitive? = null
    private var remaining = if (names.isEmpty()) SESSION_FRAMES else MAX_SESSIONS * SESSION_FRAMES

    fun next(prompt: () -> String, parse: (String) -> JsonObject): JsonObject? {
        while (true) {
            if (remaining-- <= 0) throw SessionEnd("LIMIT_REACHED")
            if (mode == ChannelMode.PROMPT) send(prompt(), STDERR_FILENO)
            val line = reader.next { ready(STDIN_FILENO) }
            if (reader.closed) return null
            checkTime()
            when (mode) {
                ChannelMode.MCP -> {
                    var args: JsonObject? = null
                    val response = connection.receive(line, { sessionSchema(network, names) }) { request, name, input ->
                        if (name != SESSION_TOOL) null else {
                            id = request
                            args = input
                            JsonObject(emptyMap())
                        }
                    }
                    args?.let { return it }
                    response?.let { send("$it\n") }
                }
                ChannelMode.JSONL -> {
                    val command = try {
                        line?.let(::readEnvelope)
                    } catch (_: DefinitionException) {
                        null
                    }
                    if (command != null) return command
                    reply(sessionError("INVALID_INPUT"))
                }
                ChannelMode.PROMPT -> return parse(line.orEmpty().trim())
            }
        }
    }

    fun reply(response: JsonObject) {
        val json = if (mode == ChannelMode.MCP) {
            val key = if ("code" in response) "error" else "observation"
            connection.response(checkNotNull(id), result(key, response))
        } else response
        send("$json\n")
        if (mode == ChannelMode.PROMPT) sessionHint(response)?.let { send("$it\n", STDERR_FILENO) }
        id = null
    }

    private fun checkTime() {
        budget.expiry()?.let { throw SessionEnd(it) }
    }

    private fun ready(fd: Int) {
        while (true) {
            context.ensureActive()
            if (fd == STDIN_FILENO) checkTime()
            if (it.skrape.cli.image.stop_signal() != 0) throw CancellationException()
            when (live_ready(fd, 50)) {
                1 -> return
                0 -> if (fd != STDIN_FILENO && budget.expiry() != null) throw OutputFailure()
                else -> throw OutputFailure()
            }
        }
    }

    fun send(text: String, fd: Int = STDOUT_FILENO) {
        val bytes = text.encodeToByteArray()
        bytes.usePinned { buffer ->
            var offset = 0
            while (offset < bytes.size) {
                ready(fd)
                // Never exceed the POSIX minimum atomic write size after polling a pipe.
                val n = write(fd, buffer.addressOf(offset), minOf(512, bytes.size - offset).toULong())
                if (n > 0) offset += n.toInt()
                else if (n == 0L || errno != EINTR) throw OutputFailure()
            }
        }
    }
}
