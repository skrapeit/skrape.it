package it.skrape.cli

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** v1 preflight failures. Rejected jobs and recipes cannot start an evaluation. */
public enum class PreflightCode {
    INVALID_INPUT, UNSUPPORTED_VERSION, UNSUPPORTED_OPERATION, DUPLICATE_ID, INVALID_CSS, INVALID_LIMIT, CAPABILITY_UNAVAILABLE,
}

/** The JSON Pointer [pointer] addresses the rule, never the input HTML or its values. */
public class DefinitionException internal constructor(
    public val code: PreflightCode,
    public val pointer: String,
) : IllegalArgumentException("$code at $pointer")

internal const val MAX_INTEGER = 9007199254740991L
private const val MAX_DEFINITION_UNITS = 128 * 1024
internal val identifier = Regex("[A-Za-z][A-Za-z0-9._-]{0,63}")

@OptIn(ExperimentalSerializationApi::class)
private val parser = Json {
    maxNestingDepth = 5
    exceptionsWithDebugInfo = false
}

/** Read a bounded JSON object, rejecting duplicate keys and excessive nesting. */
public fun readDefinition(json: String): JsonObject = parseObject(json, MAX_DEFINITION_UNITS)

/** Parse one result line, allowing space for expanded rows and diagnostic objects. */
public fun readRecord(json: String): JsonObject = parseObject(json, 2 * 1024 * 1024)

@OptIn(ExperimentalSerializationApi::class)
private val envelope = Json(parser) { maxNestingDepth = 16 }

/** Read a bounded protocol envelope. Throws [DefinitionException] for invalid JSON or duplicate keys. */
public fun readEnvelope(json: String): JsonObject = parseObject(json, MAX_DEFINITION_UNITS, envelope)

private fun parseObject(json: String, units: Int, decoder: Json = parser): JsonObject {
    if (json.length > units) reject("", PreflightCode.INVALID_LIMIT)
    val members = json.memberCount()
    val root = try {
        decoder.parseToJsonElement(json) as? JsonObject ?: reject("")
    } catch (_: SerializationException) {
        reject("")
    }
    // JsonObject collapses repeated keys, even when encoded with different escapes.
    if (members != root.memberCount()) reject("")
    return root
}

private fun JsonElement.memberCount(): Int = when (this) {
    is JsonObject -> size + values.sumOf { it.memberCount() }
    is JsonArray -> sumOf { it.memberCount() }
    is JsonPrimitive -> 0
}

internal fun JsonElement?.idAt(pointer: String): String =
    textAt(pointer).takeIf(identifier::matches) ?: reject(pointer)

internal fun JsonElement?.textAt(pointer: String): String =
    (this as? JsonPrimitive)?.takeIf { it.isString }?.content ?: reject(pointer)

// JSON Schema integers include 1.0 and 1e0. Keep the decimal digits exact across targets.
private val jsonNumber = Regex("""(-?)(0|[1-9][0-9]*)(?:[.]([0-9]+))?(?:[eE]([+-]?[0-9]+))?""")

/** Read an exact non-negative JSON integer or fail preflight at [pointer]. */
public fun JsonElement?.countAt(pointer: String): Long {
    val raw = (this as? JsonPrimitive)?.takeUnless { it.isString }?.content ?: reject(pointer)
    val match = jsonNumber.matchEntire(raw) ?: reject(pointer)
    val (sign, whole, fraction, power) = match.destructured
    val digits = (whole + fraction).trimStart('0')
    if (digits.isEmpty()) return 0
    if (sign.isNotEmpty()) reject(pointer)
    val exponent = power.ifEmpty { "0" }.toIntOrNull() ?: reject(pointer)
    if (exponent !in -MAX_DEFINITION_UNITS..MAX_DEFINITION_UNITS) reject(pointer)
    val places = digits.length - fraction.length + exponent
    if (places !in 1..MAX_INTEGER.toString().length || digits.drop(places).any { it != '0' }) reject(pointer)
    return digits.take(places).padEnd(places, '0').unsignedValue() ?: reject(pointer)
}

internal fun String.unsignedValue(): Long? =
    takeIf { all { it in '0'..'9' } }?.toLongOrNull()?.takeIf { it <= MAX_INTEGER }

/** Count Unicode code points for JSON Schema length limits. */
public fun String.codePointCount(): Int =
    length - indices.count { index -> this[index].isHighSurrogate() && getOrNull(index + 1)?.isLowSurrogate() == true }

private fun String.memberCount(): Int {
    var count = 0
    var quoted = false
    var escaped = false
    for (char in this) {
        when {
            quoted && char < ' ' -> reject("")
            escaped -> escaped = false
            quoted && char == '\\' -> escaped = true
            char == '"' -> quoted = !quoted
            !quoted && char == ':' -> count++
        }
    }
    return count
}

internal fun reject(pointer: String, code: PreflightCode = PreflightCode.INVALID_INPUT): Nothing =
    throw DefinitionException(code, pointer)
