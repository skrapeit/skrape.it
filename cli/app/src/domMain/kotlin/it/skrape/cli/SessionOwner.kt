package it.skrape.cli

import it.skrape.browser.dom.DomWorker
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.serialization.json.*

/** The sole reader waits for a reply before dispatching the next frame. Never queue another act. */
internal class SessionMailbox {
    private val commands = Channel<JsonObject>(1)
    private val replies = Channel<JsonObject>(1)

    suspend fun exchange(request: JsonObject): JsonObject {
        if (!commands.trySend(request).isSuccess) return sessionError("DENIED")
        return replies.receiveCatching().getOrNull() ?: sessionError("SESSION_EXPIRED")
    }

    suspend fun receive(budget: SessionBudget): JsonObject {
        val request = withTimeoutOrNull(budget.idleRemaining) { commands.receive() }
            ?: throw SessionEnd("SESSION_IDLE_TIMEOUT")
        budget.expiry()?.let { throw SessionEnd(it) }
        return request
    }

    fun respond(reply: JsonObject) {
        check(replies.trySend(reply).isSuccess)
    }

    fun finish() {
        commands.close()
        replies.close()
    }
}

internal fun DomWorker.shell(options: ShellOptions): Int = supervised {
    coroutineScope {
        val owner = SessionOwner(this, this@shell, options)
        try {
            withTimeoutOrNull(options.budget.remaining) { owner.run() } ?: 4
        } catch (_: SessionEnd) {
            4
        } finally {
            owner.shutdown()
        }
    }
}

private class ManagedPage(val mailbox: SessionMailbox, val job: kotlinx.coroutines.Job) {
    var handle = JsonObject(emptyMap())
        private set

    suspend fun request(command: JsonObject): JsonObject {
        val response = mailbox.exchange(command)
        if ("session" in response) {
            handle = JsonObject(response.filterKeys { it == "session" || it == "revision" })
        }
        return response
    }
}

private class SessionOwner(
    private val scope: CoroutineScope,
    private val worker: DomWorker,
    private val options: ShellOptions,
) {
    private val prompt = ShellPrompt()
    private val stream = SessionStream(options.mode, options.budget, options.network, options.pages.keys)
    private val live = mutableMapOf<String, ManagedPage>()
    private var opens = 0

    suspend fun run(): Int {
        while (true) {
            prune()
            val command = stream.next(
                prompt = { "skrape [${prompt.selected ?: "-"}] open NAME | sessions | use NAME | @NAME status | close | quit > " },
                parse = { line -> prompt.command(line, live.mapValues { it.value.handle }) },
            ) ?: return 0
            prune()
            if (options.mode == ChannelMode.PROMPT && command.isEmpty()) return 0
            val response = dispatch(command)
            if ("code" !in response) options.budget.activity()
            stream.reply(response)
        }
    }

    private fun prune() {
        live.entries.removeAll { !it.value.job.isActive }
        if (prompt.selected !in live) prompt.select(null)
    }

    private suspend fun dispatch(command: JsonObject): JsonObject {
        when (command.text("op")) {
            "sessions" -> {
                if (command.size != 1) return sessionError("INVALID_INPUT")
                return buildJsonObject {
                    put("sessions", JsonObject(live.mapValues { it.value.handle }))
                    put("available", JsonArray(options.pages.keys.map(::JsonPrimitive)))
                    prompt.selected?.let { put("selected", it) }
                }
            }
            "open", "use" -> {
                if (command.keys != setOf("op", "name")) return sessionError("INVALID_INPUT")
                val name = command.text("name") ?: return sessionError("INVALID_INPUT")
                val response = if (command.text("op") == "open") open(name) else {
                    if (options.mode != ChannelMode.PROMPT) return sessionError("DENIED")
                    live[name]?.handle ?: return sessionError("DENIED")
                }
                if (options.mode == ChannelMode.PROMPT && "session" in response) prompt.select(name)
                return response
            }
        }
        val handle = command.text("session") ?: return sessionError("DENIED")
        val page = live.values.singleOrNull { it.handle.text("session") == handle } ?: return sessionError("DENIED")
        val response = page.request(command)
        if ("closed" in response) page.job.join()
        return response
    }

    private suspend fun open(name: String): JsonObject {
        val create = options.pages[name] ?: return sessionError("DENIED")
        if (name in live) return sessionError("ALREADY_OPEN")
        if (opens >= MAX_GRANT_CALLS) return sessionError("LIMIT_REACHED")
        opens++
        val mailbox = SessionMailbox()
        val settings = create()
        val job = scope.launch {
            try {
                worker.interact(settings, mailbox)
            } finally {
                mailbox.finish()
            }
        }
        val page = ManagedPage(mailbox, job)
        live[name] = page
        val reply = page.request(buildJsonObject { put("op", "open") })
        if ("session" !in reply) {
            live.remove(name)
            job.cancelAndJoin()
        }
        return reply
    }

    fun shutdown() {
        live.values.forEach { it.job.cancel() }
    }
}
