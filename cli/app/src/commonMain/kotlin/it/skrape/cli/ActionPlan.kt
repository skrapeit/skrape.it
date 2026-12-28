package it.skrape.cli

import kotlinx.serialization.json.*

internal const val MAX_STEPS = 32
internal enum class Operation { FILL, CLICK, ENTER, WAIT, ASSERT }

internal class Action(val operation: Operation, val selector: String, val parameter: String?) {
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
        if (value != type) put("selector", value.substringAfter(':'))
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
    fun string(key: String) = (node[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
        ?: invalidPlan("$pointer/$key")
    val type = string("type")
    val operation = Operation.entries.firstOrNull { type == it.name.lowercase() }
        ?: throw ReplayFailure("UNSUPPORTED_OPERATION", "$pointer/type")
    val selector = if (operation == Operation.ENTER) "" else string("selector")
    val parameter = if (operation == Operation.FILL) string("parameter") else null
    if (parameter != null && !Job.validId(parameter)) invalidPlan("$pointer/parameter")
    val valid = when (operation) {
        Operation.CLICK, Operation.FILL -> validTarget(selector, mutation = true)
        Operation.ASSERT, Operation.WAIT -> validTarget(selector, mutation = false)
        Operation.ENTER -> true
    }
    if (!valid) throw ReplayFailure("INVALID_CSS", "$pointer/selector")
    val action = Action(operation, selector, parameter)
    if (node != action.definition()) invalidPlan(pointer)
    return action
}

internal fun parseSteps(plan: JsonObject): List<Action> {
    val actions = mutableListOf<Action>()
    planSteps(plan).forEachIndexed { index, json ->
        val action = step(index, json)
        if (action.operation == Operation.ENTER && actions.lastOrNull()?.operation != Operation.FILL) {
            invalidPlan("/steps/$index")
        }
        actions += action
    }
    return actions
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
