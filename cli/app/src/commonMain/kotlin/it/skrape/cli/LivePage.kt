package it.skrape.cli

import kotlinx.serialization.json.*
import kotlin.uuid.Uuid

internal fun sessionError(code: String): JsonObject = buildJsonObject {
    put("code", code)
    put("retryable", false)
}

internal class LivePage(private val options: SessionOptions, initial: Snapshot) {
    private val handle = "s${Uuid.random()}"
    private val used = mutableSetOf<Int>()
    private var current = checkNotNull(initial.html)
    private var evaluation = options.rule.evaluate(current, initial.base)
    var closed = false
        private set

    fun opened() = state {}

    fun prompt(line: String): JsonObject = buildJsonObject {
        put("session", handle)
        put("ifRevision", used.size)
        put("op", line.substringBefore(' '))
        if (' ' in line) put("step", line.substringAfter(' ').toIntOrNull() ?: -1)
    }

    suspend fun request(args: JsonObject, advance: suspend (Action) -> Snapshot): JsonObject {
        if (closed || args.text("session") != handle) return sessionError("DENIED")
        if (args["ifRevision"] != JsonPrimitive(used.size)) return sessionError("STALE_REVISION")
        val op = args.text("op")
        val keys = setOf("op", "session", "ifRevision")
        if (args.keys != (if (op == "act") keys + "step" else keys)) return sessionError("INVALID_INPUT")
        return when (op) {
            "inspect" -> inspect()
            "extract" -> state {
                put("complete", evaluation.complete && evaluation.diagnostics.isEmpty())
                put("rows", JsonArray(evaluation.rows))
                putEvidence("input", evaluation.evidence, null)
                putJsonArray("diagnostics") { evaluation.diagnostics.forEach { add(it.code.name) } }
            }
            "act" -> act(args["step"], advance)
            "export" -> if (used.isEmpty()) sessionError("NO_STEPS") else state {
                putJsonObject("bundle") {
                    val reviewed = used.map { options.plan.steps[it] }
                    put("plan", readDefinition(ActionPlan(reviewed, emptyMap()).definition))
                    put("recipe", readDefinition(options.rule.definition))
                }
            }
            "close" -> {
                closed = true
                state { put("closed", true) }
            }
            else -> sessionError("INVALID_INPUT")
        }
    }

    private fun inspect() = state {
        putJsonArray("actions") {
            options.plan.steps.forEachIndexed { index, action ->
                if (index !in used) addJsonObject {
                    put("step", index + 1)
                    put("action", action.definition())
                    if (action.operation != Operation.ENTER) put("matched", targetCount(current, action.selector))
                }
            }
        }
    }

    private suspend fun act(value: JsonElement?, advance: suspend (Action) -> Snapshot): JsonObject {
        val step = (value as? JsonPrimitive)?.intOrNull
        val actions = options.plan.steps
        if (step == null || value != JsonPrimitive(step) || step !in 1..actions.size) return sessionError("INVALID_INPUT")
        val index = step - 1
        val action = actions[index]
        if (index in used || action.operation == Operation.ENTER && used.lastOrNull() != index - 1) {
            return sessionError("DENIED")
        }
        if (action.operation != Operation.WAIT && action.operation != Operation.ENTER) {
            val count = targetCount(current, action.selector) ?: return sessionError("LIMIT_REACHED")
            if (count != 1) return sessionError("ACTION_TARGET_COUNT")
        }
        val page = advance(action)
        if (page.html == null) {
            closed = true
            return sessionError(page.error)
        }
        val before = evaluation.rows.singleOrNull().orEmpty()
        current = page.html
        evaluation = options.rule.evaluate(current, page.base)
        val after = evaluation.rows.singleOrNull().orEmpty()
        used += index
        return state {
            putJsonArray("changed") {
                (before.keys + after.keys).filter { before[it] != after[it] }.forEach { add(it) }
            }
        }
    }

    private fun state(body: JsonObjectBuilder.() -> Unit): JsonObject {
        val json = buildJsonObject {
            put("session", handle)
            put("revision", used.size)
            put("untrusted", true)
            body()
        }
        return if (json.toString().encodeToByteArray().size <= MCP_RESULT_BYTES - 128) json
        else sessionError("LIMIT_REACHED")
    }
}
