@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package it.skrape.cli

import it.skrape.browser.BrowserActions
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.dom.DomPageSession
import it.skrape.browser.dom.DomWorker
import it.skrape.browser.dom.RenderedDocument
import it.skrape.cli.image.live_ready
import kotlinx.cinterop.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import platform.posix.*
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

internal class SessionEnd(val code: String) : Exception()

internal fun DomWorker.foreground(options: SessionOptions): Int = supervised {
    val client = SessionClient(options)
    try {
        withTimeoutOrNull(options.budget.remaining) {
            if (!client.awaitOpen()) return@withTimeoutOrNull 0
            if (options.url != null) {
                connected(options.url, client)
            } else {
                DomPageSession(this@foreground, checkNotNull(options.html)).use { page ->
                    client.serve(null, page::snapshot)
                }
            }
            client.finish()
        } ?: client.fail("SESSION_EXPIRED")
    } catch (failure: SessionEnd) {
        client.fail(failure.code)
    } catch (_: BrowserTimeout) {
        client.fail("TIMEOUT")
    } catch (_: BrowserFailure) {
        client.fail("ACQUISITION_FAILED")
    } catch (_: InputFailure) {
        client.fail("DENIED")
    }
}

// Fixed text only. Never copy a page value, selector or user input into the terminal.
private fun sessionHint(response: JsonObject): String? = when (response.text("code")) {
    "INVALID_INPUT" -> "Use inspect to find a step number, then enter act N."
    "DENIED" -> "Use inspect to see unused steps. Enter must follow its fill."
    "NO_STEPS" -> "Complete a step before exporting the plan."
    "ACTION_TARGET_COUNT" -> "Check the target count with inspect. The action requires exactly one match."
    "WAIT_TIMEOUT" -> "The expected state did not appear. Check the last confirmed step."
    "ACTION_UNCERTAIN" -> "The action may have taken effect. Do not retry it automatically."
    null -> if ("changed" in response) "Step confirmed. Use extract to check the current values." else null
    else -> null
}

// One owner reads one complete request, commits at most one action, then flushes one reply.
internal class SessionClient(private val options: SessionOptions) {
    private val reader = FrameReader()
    private val connection = Connection()
    val lifetime = options.budget.lifetime
    private var frames = 0
    private var id: JsonPrimitive? = null
    private var mutating = false
    var pending = false
        private set
    private var failed = false
    private var live: LivePage? = null

    fun finish(): Int = when {
        pending -> fail("ACQUISITION_FAILED")
        failed -> 4
        else -> 0
    }

    fun awaitOpen(): Boolean {
        while (true) {
            val command = next(null) ?: return false
            if (command.keys == setOf("op") && command.text("op") == "open") return true
            reply(sessionError("INVALID_INPUT"))
        }
    }

    suspend fun serve(
        base: String?,
        snapshot: suspend (BrowserActions.() -> Unit) -> RenderedDocument,
        opening: Duration = HTTP_SECONDS.seconds,
    ) {
        val guard = EnterGuard()
        var document = withTimeoutOrNull(opening) { snapshot {} } ?: throw SessionEnd("TIMEOUT")
        val initial = perform(base, null, snapshot, document)
        if (initial.html == null) throw SessionEnd(initial.error)
        val page = LivePage(options, initial)
        live = page
        reply(page.opened())
        while (!page.closed) {
            val args = next(page) ?: return
            currentCoroutineContext().ensureActive()
            val response = page.request(args) { action ->
                mutating = action.operation in setOf(Operation.CLICK, Operation.ENTER, Operation.FILL)
                val step = ActionPlan(listOf(action), options.plan.values)
                val wait = action.operation == Operation.WAIT
                withTimeoutOrNull(if (wait) 15.seconds else 10.seconds) {
                    perform(base, step, { commands -> snapshot(commands).also { document = it } }, document, guard)
                } ?: throw SessionEnd(if (wait) "WAIT_TIMEOUT" else "TIMEOUT")
            }
            if (page.closed && "code" in response) failed = true
            reply(response)
        }
    }

    fun fail(reason: String): Int {
        val code = if (mutating) "ACTION_UNCERTAIN" else reason
        if (pending) reply(live?.failure(code) ?: sessionError(code))
        else send("$code\n", STDERR_FILENO)
        return 4
    }

    private fun next(page: LivePage?): JsonObject? {
        while (true) {
            if (++frames > 128) throw SessionEnd("LIMIT_REACHED")
            if (options.mode == ChannelMode.PROMPT) {
                if (page == null) {
                    pending = true
                    return buildJsonObject { put("op", "open") }
                }
                send("skrape [rev ${page.revision}, ${page.remainingSteps} steps left, " +
                    "${page.remainingSeconds}s total left] status | inspect | act N | extract | export | close > ", STDERR_FILENO)
            }
            val line = reader.next { ready(STDIN_FILENO) }
            if (reader.closed) return null
            checkTime()
            pending = true
            when (options.mode) {
                ChannelMode.MCP -> {
                    var args: JsonObject? = null
                    val response = connection.receive(line, { sessionSchema(options.url != null) }) { request, name, input ->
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
                ChannelMode.PROMPT -> return checkNotNull(page).prompt(line.orEmpty().trim())
            }
            pending = false
        }
    }

    private fun reply(response: JsonObject) {
        val json = if (options.mode == ChannelMode.MCP) {
            val key = if ("code" in response) "error" else "observation"
            connection.response(checkNotNull(id), result(key, response))
        } else response
        // A slow action does not spend the caller's next idle budget.
        // Partial frames, discovery and errors must never renew it.
        if ("code" !in response) options.budget.activity()
        send("$json\n")
        if (options.mode == ChannelMode.PROMPT) {
            sessionHint(response)?.let { send("$it\n", STDERR_FILENO) }
        }
        pending = false
        mutating = false
        id = null
    }

    private fun checkTime() {
        options.budget.expiry()?.let { throw SessionEnd(it) }
    }

    private fun ready(fd: Int) {
        while (true) {
            if (fd == STDIN_FILENO) checkTime()
            if (it.skrape.cli.image.stop_signal() != 0) throw CancellationException()
            when (live_ready(fd, 50)) {
                1 -> return
                0 -> if (fd != STDIN_FILENO && options.budget.expiry() != null) throw OutputFailure()
                else -> throw OutputFailure()
            }
        }
    }

    private fun send(text: String, fd: Int = STDOUT_FILENO) {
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
