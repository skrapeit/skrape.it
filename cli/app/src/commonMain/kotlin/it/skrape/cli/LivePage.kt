package it.skrape.cli

import kotlinx.serialization.json.*
import kotlin.uuid.Uuid

internal fun sessionError(code: String): JsonObject = buildJsonObject {
    put("code", code)
    put("retryable", false)
}

internal fun JsonObjectBuilder.promptOperation(line: String) {
    put("op", line.substringBefore(' '))
    if (' ' in line) {
        val target = line.substringAfter(' ')
        if (target.startsWith("r")) put("ref", target) else put("step", target.toIntOrNull() ?: -1)
    }
}

internal class LivePage(private val options: SessionOptions, initial: Snapshot) {
    private val handle = "s${Uuid.random()}"
    private val used = mutableSetOf<Int>()
    private var attempted: Int? = null
    private val references = mutableMapOf<Int, String>()
    private var changed = emptyList<String>()
    private var current = checkNotNull(initial.html)
    private var evaluation = options.rule.evaluate(current, initial.base)
    var closed = false
        private set

    val revision get() = used.size
    val remainingSeconds get() = options.budget.remaining.inWholeSeconds.coerceAtLeast(0)
    val remainingSteps get() = options.plan.steps.indices.count(::remaining)

    private fun remaining(index: Int): Boolean {
        if (index in used) return false
        // Enter remains possible until its fill is followed by a different action.
        return options.plan.steps[index].operation != Operation.ENTER ||
            index - 1 !in used || used.lastOrNull() == index - 1
    }

    fun opened() = state {}

    fun prompt(line: String): JsonObject = buildJsonObject {
        put("session", handle)
        put("ifRevision", revision)
        promptOperation(line)
    }

    suspend fun request(args: JsonObject, advance: suspend (Action) -> Snapshot): JsonObject {
        if (closed || args.text("session") != handle) return sessionError("DENIED")
        val expectedRevision = args.number("ifRevision") ?: return sessionError("INVALID_INPUT")
        if (expectedRevision != revision) return sessionError("STALE_REVISION")
        val op = args.text("op")
        val keys = setOf("op", "session", "ifRevision")
        // A reference identifies a unique observation in the frozen snapshot, never a live node.
        if (op == "inspect" && args.keys == keys + "ref") {
            val index = references.entries.singleOrNull { it.value == args.text("ref") }?.key
                ?: return sessionError("DENIED")
            return inspect(index)
        }
        if (args.keys != (if (op == "act") keys + "step" else keys)) return sessionError("INVALID_INPUT")
        return when (op) {
            "status" -> state {
                put("engine", "dom")
                put("network", options.url != null)
                put("remainingSteps", remainingSteps)
                put("remainingSeconds", remainingSeconds)
                put("idleSeconds", options.budget.idleSeconds)
            }
            "inspect" -> inspect()
            "extract" -> state {
                put("complete", evaluation.complete && evaluation.diagnostics.isEmpty())
                put("rows", JsonArray(evaluation.rows))
                putEvidence("input", evaluation.evidence, null)
                putJsonArray("diagnostics") { evaluation.diagnostics.forEach { add(it.code.name) } }
            }
            "act" -> act(args.number("step") ?: return sessionError("INVALID_INPUT"), advance)
            "changes" -> changes()
            "export" -> export()
            "close" -> {
                closed = true
                state { put("closed", true) }
            }
            else -> sessionError("INVALID_INPUT")
        }
    }

    private fun export(): JsonObject {
        if (used.isEmpty()) return sessionError("NO_STEPS")
        val plan = ActionPlan(used.map { options.plan.steps[it] }, emptyMap()).definition
        val recipe = options.rule.definition
        val path = options.exportDirectory ?: return state {
            putJsonObject("bundle") {
                put("plan", readDefinition(plan))
                put("recipe", readDefinition(recipe))
            }
        }
        // Only the launch command can grant a destination. Keep the receipt path-free.
        return try {
            directory(path, create = true) { files ->
                files.write("plan.json", plan)
                files.write("recipe.json", recipe)
            }
            state { put("saved", true) }
        } catch (_: SaveConflict) {
            sessionError("EXPORT_EXISTS")
        } catch (_: InputFailure) {
            sessionError("EXPORT_FAILED")
        } catch (_: OutputFailure) {
            sessionError("EXPORT_FAILED")
        }
    }

    private fun inspect(only: Int? = null) = state {
        putJsonArray("actions") {
            options.plan.steps.forEachIndexed { index, action ->
                if ((only == null || index == only) && remaining(index)) addJsonObject {
                    put("step", index + 1)
                    put("action", action.definition())
                    if (action.operation != Operation.ENTER) {
                        val count = targetCount(current, action.selector)
                        put("matched", count)
                        if (count == 1) put("ref", references.getOrPut(index) {
                            "r" + Uuid.random().toString().replace("-", "").take(16)
                        })
                    }
                }
            }
        }
    }

    private fun JsonObject.number(name: String): Int? = try {
        get(name).countAt("/$name").takeIf { it <= MAX_STEPS }?.toInt()
    } catch (_: DefinitionException) {
        null
    }

    fun failure(code: String, matched: Int? = null): JsonObject {
        val step = attempted ?: return sessionError(code)
        return buildJsonObject {
            put("code", code)
            put("retryable", false)
            put("step", step)
            put("revision", revision)
            matched?.let { put("matched", it) }
            used.lastOrNull()?.let { index ->
                put("lastObservation", checkpoint(index, options.plan.steps[index], current.digest()))
            }
        }
    }

    private suspend fun act(step: Int, advance: suspend (Action) -> Snapshot): JsonObject {
        val actions = options.plan.steps
        if (step !in 1..actions.size) return sessionError("INVALID_INPUT")
        val index = step - 1
        val action = actions[index]
        if (index in used || action.operation == Operation.ENTER && used.lastOrNull() != index - 1) {
            return sessionError("DENIED")
        }
        attempted = step
        val page = advance(action)
        if (page.html == null) {
            closed = page.error != "ACTION_TARGET_COUNT" || action.operation == Operation.WAIT
            return failure(page.error, page.matched).also { attempted = null }
        }
        attempted = null
        val before = evaluation.rows.singleOrNull().orEmpty()
        current = page.html
        evaluation = options.rule.evaluate(current, page.base)
        val after = evaluation.rows.singleOrNull().orEmpty()
        used += index
        references.clear()
        changed = (before.keys + after.keys).filter { before[it] != after[it] }
        return changes()
    }

    private fun changes() = state {
        putJsonArray("changed") { changed.forEach { add(it) } }
    }

    private fun state(body: JsonObjectBuilder.() -> Unit): JsonObject {
        val json = buildJsonObject {
            put("session", handle)
            put("revision", revision)
            put("untrusted", true)
            body()
        }
        return if (json.toString().encodeToByteArray().size <= MCP_RESULT_BYTES - 128) json
        else sessionError("LIMIT_REACHED")
    }
}
