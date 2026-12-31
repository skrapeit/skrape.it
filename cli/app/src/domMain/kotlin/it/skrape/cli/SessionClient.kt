@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package it.skrape.cli

import it.skrape.browser.BrowserActions
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.dom.DomPageSession
import it.skrape.browser.dom.DomWorker
import it.skrape.browser.dom.RenderedDocument
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import platform.posix.*
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

internal class SessionEnd(val code: String) : Exception()

internal fun DomWorker.foreground(options: SessionOptions): Int = supervised {
    interact(options, null)
}

internal suspend fun DomWorker.interact(options: SessionOptions, mailbox: SessionMailbox?): Int {
    val stream = if (mailbox == null) SessionStream(currentCoroutineContext(), options.mode, options.budget, options.url != null) else null
    val client = SessionClient(options, mailbox, stream)
    return try {
        withTimeoutOrNull(options.budget.remaining) {
            if (!client.awaitOpen()) return@withTimeoutOrNull 0
            if (options.url != null) {
                connected(options.url, client)
            } else {
                DomPageSession(this@interact, checkNotNull(options.html)).use { page ->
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
internal fun sessionHint(response: JsonObject): String? = when (response.text("code")) {
    "INVALID_INPUT" -> "Use inspect to find a step number, then enter act N."
    "DENIED" -> "Use inspect to see unused steps. Enter must follow its fill."
    "NO_STEPS" -> "Complete a step before exporting the plan."
    "ACTION_TARGET_COUNT" -> "Check the target count with inspect. The action requires exactly one match."
    "WAIT_TIMEOUT" -> "The expected state did not appear. Check the last confirmed step."
    "ACTION_UNCERTAIN" -> "The action may have taken effect. Do not retry it automatically."
    null -> if ("changed" in response) "Use extract to check the current values." else null
    else -> null
}

// One owner reads one complete request, commits at most one action, then flushes one reply.
internal class SessionClient(
    private val options: SessionOptions,
    private val mailbox: SessionMailbox?,
    private val stream: SessionStream?,
) {
    val lifetime = options.budget.lifetime
    private var frames = 0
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

    suspend fun awaitOpen(): Boolean {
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
        else stream?.send("$code\n", STDERR_FILENO)
        return 4
    }

    private suspend fun next(page: LivePage?): JsonObject? {
        if (++frames > SESSION_FRAMES) throw SessionEnd("LIMIT_REACHED")
        val request = when {
            mailbox != null -> mailbox.receive(options.budget)
            page == null && options.mode == ChannelMode.PROMPT -> buildJsonObject { put("op", "open") }
            else -> checkNotNull(stream).next(
                prompt = {
                    val current = checkNotNull(page)
                    "skrape [rev ${current.revision}, ${current.remainingSteps} steps left, " +
                        "${current.remainingSeconds}s total left] status | inspect | act N | changes | extract | export | close > "
                },
                parse = { checkNotNull(page).prompt(it) },
            )
        }
        pending = request != null
        return request
    }

    private fun reply(response: JsonObject) {
        if ("code" !in response) options.budget.activity()
        if (mailbox != null) mailbox.respond(response) else checkNotNull(stream).reply(response)
        pending = false
        mutating = false
    }
}
