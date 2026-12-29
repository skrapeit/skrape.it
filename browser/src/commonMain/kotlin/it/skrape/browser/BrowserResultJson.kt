package it.skrape.browser

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

@OptIn(ExperimentalSerializationApi::class)
private val resultDecoder = Json {
    maxNestingDepth = BrowserEvaluation.MAX_DEPTH
    exceptionsWithDebugInfo = false
}

internal fun validResult(source: String): Boolean = try {
    // A JSON tree merges duplicate keys, including escaped spellings. Count the original members too.
    resultDecoder.parseToJsonElement(source).checkedMembers() == source.countMembers()
} catch (_: IllegalArgumentException) {
    false
}

// The tree parser can accept unquoted tokens other than the JSON literals.
private val number = Regex("""-?(0|[1-9][0-9]*)(\.[0-9]+)?([Ee][+-]?[0-9]+)?""")
private val literals = setOf("true", "false", "null")

private fun JsonElement.checkedMembers(): Int = when (this) {
    is JsonObject -> size + values.sumOf { it.checkedMembers() }
    is JsonArray -> sumOf { it.checkedMembers() }
    is JsonPrimitive -> {
        require(isString || content in literals || number.matches(content))
        0
    }
}

private fun String.countMembers(): Int {
    var count = 0
    var quoted = false
    var escaped = false
    for (char in this) {
        when {
            quoted && char < ' ' -> throw IllegalArgumentException("Invalid control character")
            escaped -> escaped = false
            quoted && char == '\\' -> escaped = true
            char == '"' -> quoted = !quoted
            !quoted && char == ':' -> count++
        }
    }
    return count
}
