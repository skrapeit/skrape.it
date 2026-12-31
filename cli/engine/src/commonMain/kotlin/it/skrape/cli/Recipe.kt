package it.skrape.cli

import it.skrape.core.htmlDocument
import it.skrape.selects.InvalidSelectorException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Source-compatible name for recipe preflight failures. */
public typealias RecipeException = DefinitionException

/** A validated, reusable v1 definition. Each evaluation creates its own document and budgets. */
public class Recipe internal constructor(
    public val definition: String,
    internal val selector: String,
    internal val expectRows: Long?,
    internal val fields: List<Field>,
) {
    /** Whether the recipe checks that the result contains exactly one row. */
    public val expectsSingleRow: Boolean get() = expectRows == 1L

    /** Whether the recipe permits any row count, including an empty terminal page. */
    public val expectsManyRows: Boolean get() = expectRows == null

    /** A scalar row key must be declared even for an empty listing. */
    public fun declaresScalar(key: String): Boolean = fields.any { it.key == key && it.expect != Expect.MANY }

    /** Whether the recipe retains all candidates in an array for this field. */
    public fun declaresList(key: String): Boolean = fields.any { it.key == key && it.expect == Expect.MANY }

    /** Whether the field requires exactly one string and can accept an equality check. */
    public fun requiresString(key: String): Boolean =
        fields.any { it.key == key && it.expect == Expect.ONE && it.type == Conversion.STRING }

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

internal const val MAX_SELECTOR_POINTS = 1024
internal const val MAX_SELECTOR_OPERATORS = 64
internal const val MAX_FIELDS = 32
private val rootKeys = setOf("recipeVersion", "selector", "expectRows", "fields")
private val fieldKeys = setOf("key", "css", "attr", "expect", "type")
private val attribute = Regex("[a-z_:][a-z0-9_.:-]{0,127}")

private fun readRecipe(json: String): Recipe {
    val root = readDefinition(json)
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
    validateSelectors(selector, fields)
    return Recipe(json, selector, expected, fields)
}

private fun readField(value: JsonObject, path: String): Field {
    if (value.keys.any { it !in fieldKeys }) reject(path)
    val key = value["key"].idAt("$path/key")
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
        val operators = css.count { it.isWhitespace() || it in ":>+~(" }
        if (css.codePointCount() > MAX_SELECTOR_POINTS || operators > MAX_SELECTOR_OPERATORS) {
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
