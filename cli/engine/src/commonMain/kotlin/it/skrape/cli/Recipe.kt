package it.skrape.cli

import it.skrape.core.htmlDocument
import it.skrape.selects.InvalidSelectorException
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** v1 preflight failures. A rejected recipe can never start an evaluation. */
public enum class PreflightCode {
    INVALID_INPUT, UNSUPPORTED_VERSION, UNSUPPORTED_OPERATION, DUPLICATE_ID, INVALID_CSS, INVALID_LIMIT,
}

/** The JSON Pointer [pointer] addresses the rule, never the input HTML or its values. */
public class RecipeException internal constructor(
    public val code: PreflightCode,
    public val pointer: String,
) : IllegalArgumentException("$code at $pointer")

/** A validated, reusable v1 definition. Each evaluation creates its own document and budgets. */
public class Recipe internal constructor(
    internal val selector: String,
    internal val expectRows: Long?,
    internal val fields: List<Field>,
) {
    public companion object {
        /**
         * Validate all fields and selectors without access to the page. Throws [RecipeException]
         * for a malformed, unsupported or over-budget definition, with no raw input attached.
         */
        public fun parse(json: String): Recipe = readRecipe(json)
    }

    /**
     * Evaluate decoded HTML in document order, resolving relative URLs against [baseUrl].
     * No I/O. Failed fields are absent. Optional misses are explicit JSON nulls.
     */
    public fun evaluate(html: String, baseUrl: String? = null): Evaluation =
        evaluateDocument(this, html, baseUrl)
}

internal class Field(
    val key: String,
    val selector: String?,
    val attribute: String?,
    val expect: Expect,
    val type: Conversion,
)

internal enum class Expect { ONE, OPTIONAL, MANY }
internal enum class Conversion { STRING, UINT, URL }

internal const val MAX_INTEGER = 9007199254740991L
private const val MAX_RECIPE_UNITS = 128 * 1024
private const val MAX_SELECTOR_POINTS = 1024
private const val MAX_FIELDS = 32
private val rootKeys = setOf("recipeVersion", "selector", "expectRows", "fields")
private val fieldKeys = setOf("key", "css", "attr", "expect", "type")
private val identifier = Regex("[A-Za-z][A-Za-z0-9._-]{0,63}")
private val attribute = Regex("[a-z_:][a-z0-9_.:-]{0,127}")

@OptIn(ExperimentalSerializationApi::class)
private val parser = Json {
    maxNestingDepth = 5
    exceptionsWithDebugInfo = false
}

private fun readRecipe(json: String): Recipe {
    if (json.length > MAX_RECIPE_UNITS) reject("", PreflightCode.INVALID_LIMIT)
    val members = json.memberCount()
    val root = try {
        parser.parseToJsonElement(json) as? JsonObject ?: reject("")
    } catch (_: SerializationException) {
        reject("")
    }
    if (root.keys.any { it !in rootKeys }) reject("")
    if (root["recipeVersion"].countAt("/recipeVersion") != 1L) {
        reject("/recipeVersion", PreflightCode.UNSUPPORTED_VERSION)
    }
    val selector = root["selector"].textAt("/selector")
    val rows = root["expectRows"]
    val expected = if (rows == JsonPrimitive("many")) null else rows.countAt("/expectRows")
    val definitions = root["fields"] as? JsonArray ?: reject("/fields")
    if (definitions.size !in 1..MAX_FIELDS) reject("/fields")
    val keys = mutableSetOf<String>()
    val fields = definitions.mapIndexed { index, value ->
        val path = "/fields/$index"
        val field = readField(value as? JsonObject ?: reject(path), path)
        if (!keys.add(field.key)) reject("$path/key", PreflightCode.DUPLICATE_ID)
        field
    }
    // JsonObject collapses repeated keys, even when encoded with different escapes.
    if (members != root.size + definitions.sumOf { (it as JsonObject).size }) reject("")
    validateSelectors(selector, fields)
    return Recipe(selector, expected, fields)
}

private fun readField(value: JsonObject, path: String): Field {
    if (value.keys.any { it !in fieldKeys }) reject(path)
    val key = value["key"].textAt("$path/key")
    if (!identifier.matches(key)) reject("$path/key")
    val css = value["css"].textAt("$path/css").ifEmpty { null }
    val attr = value["attr"]?.textAt("$path/attr")?.ifEmpty { null }
    if (attr != null && !attribute.matches(attr)) reject("$path/attr")
    val expectation = when (value["expect"].textAt("$path/expect")) {
        "one" -> Expect.ONE
        "optional" -> Expect.OPTIONAL
        "many" -> Expect.MANY
        else -> reject("$path/expect", PreflightCode.UNSUPPORTED_OPERATION)
    }
    val type = when (value["type"]?.textAt("$path/type")) {
        null, "string" -> Conversion.STRING
        "uint" -> Conversion.UINT
        "url" -> Conversion.URL
        else -> reject("$path/type", PreflightCode.UNSUPPORTED_OPERATION)
    }
    if (type == Conversion.URL && attr != "href" && attr != "src") reject("$path/attr")
    return Field(key, css, attr, expectation, type)
}

private fun validateSelectors(selector: String, fields: List<Field>) {
    // Use the parser's own grammar even for a field that will never have a matching row.
    val empty = htmlDocument("")
    fun validate(css: String, pointer: String) {
        if (css.isBlank()) reject(pointer, PreflightCode.INVALID_CSS)
        if (css.codePointCount() > MAX_SELECTOR_POINTS || css.count { it.isWhitespace() || it in ":>+~(" } > 64) {
            reject(pointer, PreflightCode.INVALID_LIMIT)
        }
        // Exclude user regexes, escapes that could disguise them, and recursive subtree searches.
        val has = css.indexOf(":has(")
        // A relative sibling search can revisit every following subtree from every candidate.
        val wideSearch = has >= 0 && (has != css.lastIndexOf(":has(") || '+' in css || '~' in css)
        if (":matches" in css || "~=" in css || '\\' in css || wideSearch) {
            reject(pointer, PreflightCode.UNSUPPORTED_OPERATION)
        }
        try {
            empty.findAll(css)
        } catch (_: InvalidSelectorException) {
            reject(pointer, PreflightCode.INVALID_CSS)
        }
    }
    validate(selector, "/selector")
    fields.forEachIndexed { index, field ->
        field.selector?.let { validate(it, "/fields/$index/css") }
    }
}

private fun JsonElement?.textAt(pointer: String): String =
    (this as? JsonPrimitive)?.takeIf { it.isString }?.content ?: reject(pointer)

// JSON Schema integers include 1.0 and 1e0. Keep the decimal digits exact across targets.
private val jsonNumber = Regex("""(-?)(0|[1-9][0-9]*)(?:[.]([0-9]+))?(?:[eE]([+-]?[0-9]+))?""")

private fun JsonElement?.countAt(pointer: String): Long {
    val raw = (this as? JsonPrimitive)?.takeUnless { it.isString }?.content ?: reject(pointer)
    val match = jsonNumber.matchEntire(raw) ?: reject(pointer)
    val (sign, whole, fraction, power) = match.destructured
    val digits = (whole + fraction).trimStart('0')
    if (digits.isEmpty()) return 0
    if (sign.isNotEmpty()) reject(pointer)
    val exponent = power.ifEmpty { "0" }.toIntOrNull() ?: reject(pointer)
    if (exponent !in -MAX_RECIPE_UNITS..MAX_RECIPE_UNITS) reject(pointer)
    val places = digits.length - fraction.length + exponent
    if (places !in 1..MAX_INTEGER.toString().length || digits.drop(places).any { it != '0' }) reject(pointer)
    return digits.take(places).padEnd(places, '0').unsignedValue() ?: reject(pointer)
}

internal fun String.unsignedValue(): Long? =
    takeIf { all { it in '0'..'9' } }?.toLongOrNull()?.takeIf { it <= MAX_INTEGER }

internal fun String.codePointCount(): Int =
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

private fun reject(pointer: String, code: PreflightCode = PreflightCode.INVALID_INPUT): Nothing =
    throw RecipeException(code, pointer)
