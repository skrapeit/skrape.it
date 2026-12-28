package it.skrape.cli

import kotlinx.serialization.json.*

internal const val MAX_STEPS = 32
private val element = Regex("#[A-Za-z][A-Za-z0-9_-]{0,63}")
private val condition = Regex("""(?:#[A-Za-z][A-Za-z0-9_-]{0,63}|[a-z][a-z0-9-]{0,31})(\[data-[a-z][a-z0-9-]{0,31}=[A-Za-z0-9_-]{1,64}]){0,4}""")

internal enum class Operation { FILL, CLICK, ENTER, WAIT, ASSERT }

internal class Action(val operation: Operation, val selector: String, val parameter: String?) {
    // Count with the same bounded parser as extraction. Never project page data into a diagnostic.
    private val target = if (operation == Operation.ENTER) null else Recipe.parse(buildJsonObject {
        put("recipeVersion", 1)
        put("selector", selector)
        put("expectRows", 1)
        putJsonArray("fields") {
            addJsonObject {
                put("key", "target")
                put("css", "")
                put("attr", "id")
                put("expect", "optional")
            }
        }
    }.toString())

    fun count(html: String): Int? {
        val evaluation = target?.evaluate(html, null) ?: return null
        val issue = evaluation.diagnostics.firstOrNull() ?: return 1
        return issue.matched.takeIf { issue.code == RunCode.ROW_COUNT }
    }

    fun definition() = buildJsonObject {
        put("type", operation.name.lowercase())
        if (operation != Operation.ENTER) put("selector", selector)
        parameter?.let { put("parameter", it) }
    }
}

internal class ActionPlan(val steps: List<Action>, val values: Map<String, String>) {
    val definition = buildJsonObject {
        put("planVersion", 1)
        put("steps", JsonArray(steps.map(Action::definition)))
    }.toString()
}

private fun invalidPlan(path: String = ""): Nothing = throw ReplayFailure("INVALID_INPUT", path)

private fun flaggedStep(value: String): JsonObject = buildJsonObject {
    val type = value.substringBefore(':')
    put("type", type)
    if (type == "enter") {
        if (value != type) invalidPlan()
    } else {
        val rest = value.substringAfter(':', "")
        if (type == "fill") {
            put("selector", rest.substringBefore('='))
            put("parameter", rest.substringAfter('=', ""))
        } else put("selector", rest)
    }
}

private fun step(index: Int, json: JsonElement): Action {
    val pointer = "/steps/$index"
    val node = json as? JsonObject ?: invalidPlan(pointer)
    val operation = Operation.entries.firstOrNull { node["type"] == JsonPrimitive(it.name.lowercase()) }
        ?: throw ReplayFailure("UNSUPPORTED_OPERATION", "$pointer/type")
    fun string(key: String) = (node[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
        ?: invalidPlan("$pointer/$key")
    val selector = if (operation == Operation.ENTER) "" else string("selector")
    val parameter = if (operation == Operation.FILL) string("parameter") else null
    if (parameter != null && !Job.validId(parameter)) invalidPlan("$pointer/parameter")
    val valid = when (operation) {
        Operation.CLICK, Operation.FILL -> element.matches(selector)
        Operation.ASSERT, Operation.WAIT -> condition.matches(selector)
        Operation.ENTER -> true
    }
    if (!valid) throw ReplayFailure("INVALID_CSS", "$pointer/selector")
    val action = Action(operation, selector, parameter)
    if (node != action.definition()) invalidPlan(pointer)
    return action
}

internal fun parseSteps(plan: JsonObject): List<Action> {
    if (plan.keys != setOf("planVersion", "steps")) invalidPlan()
    if (plan["planVersion"] != JsonPrimitive(1)) throw ReplayFailure("UNSUPPORTED_VERSION", "/planVersion")
    val steps = plan["steps"] as? JsonArray ?: invalidPlan("/steps")
    if (steps.size !in 1..MAX_STEPS) throw ReplayFailure("INVALID_LIMIT", "/steps")
    return steps.mapIndexed(::step).also { actions ->
        for ((index, action) in actions.withIndex()) {
            if (action.operation == Operation.ENTER && actions.getOrNull(index - 1)?.operation != Operation.FILL) {
                invalidPlan("/steps/$index")
            }
        }
    }
}

internal fun plan(file: String?, flags: List<String>, parameters: List<String>): ActionPlan? {
    if (file == null && flags.isEmpty() && parameters.isEmpty()) return null
    if (file != null && flags.isNotEmpty()) invalidPlan()
    if (flags.size > MAX_STEPS || parameters.size > MAX_STEPS) throw ReplayFailure("INVALID_LIMIT")
    val definition = if (file != null) readDefinition(readFile(file, DEFINITION_BYTES)) else buildJsonObject {
        put("planVersion", 1)
        put("steps", JsonArray(flags.map(::flaggedStep)))
    }
    val actions = parseSteps(definition)
    val values = mutableMapOf<String, String>()
    for (argument in parameters) {
        val name = argument.substringBefore('=')
        val value = argument.substringAfter('=', "")
        if (!Job.validId(name) || '=' !in argument || name in values || value.length > 256) invalidPlan()
        values[name] = value
    }
    val required = actions.mapNotNull { it.parameter }.toSet()
    if (!values.keys.containsAll(required)) throw ReplayFailure("MISSING_PARAMETER")
    if (values.keys != required) invalidPlan()
    return ActionPlan(actions, values)
}
