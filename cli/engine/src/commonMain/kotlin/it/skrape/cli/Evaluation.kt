package it.skrape.cli

import it.skrape.core.htmlDocument
import it.skrape.selects.Doc
import it.skrape.selects.DocElement
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** v1 failures for a valid recipe. Only [RunCode.LIMIT_REACHED] means processing stopped early. */
public enum class RunCode {
    ROW_COUNT, FIELD_COUNT, MISSING_ATTRIBUTE, INVALID_VALUE, UNRESOLVED_URL, LIMIT_REACHED,
}

/**
 * [rule] is the JSON Pointer into the recipe. [row] is one-based. [matched] is exact or
 * absent when processing stopped before selection. Diagnostics contain no page data.
 */
public data class Diagnostic(
    public val code: RunCode,
    public val rule: String,
    public val matched: Int? = null,
    public val row: Int? = null,
    public val field: String? = null,
)

/** Ordered observations. [complete] concerns coverage, so ambiguous fields can still have complete coverage. */
public class Evaluation internal constructor(
    public val rows: List<JsonObject>,
    public val diagnostics: List<Diagnostic>,
    public val evidence: List<MatchGroup> = emptyList(),
) {
    public val complete: Boolean get() = diagnostics.none { it.code == RunCode.LIMIT_REACHED }
}

/** A compact range of references, including candidates for ambiguous fields. No page data. */
public class MatchGroup internal constructor(
    public val row: Int,
    public val field: String,
    public val rule: String,
    public val count: Int,
    public val conversion: String,
)

/** Maximum decoded UTF-8 bytes per page across the CLI input providers. */
public const val DOCUMENT_BYTES: Int = 1024 * 1024
private const val MAX_HTML_UNITS = DOCUMENT_BYTES
/** Maximum effective base length in UTF-16 code units. */
public const val MAX_BASE_UNITS: Int = 2048
private const val MAX_ELEMENTS = 4096
private const val MAX_DEPTH = 96
private const val MAX_ROWS = 100
private const val MAX_MATCHES_PER_FIELD = 256
private const val MAX_SCALAR_POINTS = 4096
private const val MAX_FIELD_CHECKS = 1024
private const val MAX_VALUES = 4096
private const val MAX_VALUE_POINTS = 65536

/** Machine-readable budgets for a single evaluation. Input bytes are limited by the caller. */
public fun evaluationLimits(): Map<String, Int> = mapOf(
    "documentUnits" to MAX_HTML_UNITS,
    "baseUrlUnits" to MAX_BASE_UNITS,
    "fields" to MAX_FIELDS,
    "selectorCodePoints" to MAX_SELECTOR_POINTS,
    "selectorOperators" to MAX_SELECTOR_OPERATORS,
    "elements" to MAX_ELEMENTS,
    "depth" to MAX_DEPTH,
    "rows" to MAX_ROWS,
    "matchesPerField" to MAX_MATCHES_PER_FIELD,
    "fieldChecks" to MAX_FIELD_CHECKS,
    "convertedCandidates" to MAX_VALUES,
    "scalarCodePoints" to MAX_SCALAR_POINTS,
    "totalCodePoints" to MAX_VALUE_POINTS,
)

internal fun evaluateDocument(recipe: Recipe, html: String, baseUrl: String?): Evaluation {
    if (html.length > MAX_HTML_UNITS || baseUrl.orEmpty().length > MAX_BASE_UNITS) return overBudget()
    val base = baseUrl?.takeIf { it.isHttpUrl() }.orEmpty()
    val document = parseWithinBudget(html, base) ?: return overBudget()
    val matches = document.findAll(recipe.selector)
    if (recipe.expectRows != null && matches.size.toLong() != recipe.expectRows) {
        return Evaluation(emptyList(), listOf(Diagnostic(RunCode.ROW_COUNT, "/selector", matches.size)))
    }
    val links = Links(base, document.findFirstOrNull("base[href]") != null)
    return Projection(links).read(matches, recipe.fields)
}

private fun overBudget(): Evaluation =
    Evaluation(emptyList(), listOf(Diagnostic(RunCode.LIMIT_REACHED, "")))

internal fun parseWithinBudget(html: String, baseUri: String = ""): Doc? {
    val document = try {
        htmlDocument(html, baseUri = baseUri)
    } catch (_: IllegalArgumentException) {
        // The parser enforces copy and formatting work budgets during HTML recovery.
        return null
    }
    return document.takeIf { it.withinBudget() }
}

// Nested rows can revisit the same descendants. Bound depth as well as total selector scope.
private fun Doc.withinBudget(): Boolean {
    var level = children
    var count = 1
    var depth = 0
    while (level.isNotEmpty()) {
        count += level.size
        if (++depth > MAX_DEPTH || count > MAX_ELEMENTS) return false
        level = level.flatMap { it.children }
    }
    return true
}

private class Projection(private val links: Links) {
    private val rows = mutableListOf<JsonObject>()
    private val diagnostics = mutableListOf<Diagnostic>()
    private val evidence = mutableListOf<MatchGroup>()
    private var checks = 0
    private var values = 0
    private var points = 0

    fun read(matches: List<DocElement>, fields: List<Field>): Evaluation {
        for ((index, row) in matches.withIndex()) {
            if (index >= MAX_ROWS) {
                diagnostics += Diagnostic(RunCode.LIMIT_REACHED, "/selector", matches.size)
                break
            }
            if (!readRow(row, index + 1, fields)) break
        }
        return Evaluation(rows.toList(), diagnostics.toList(), evidence.toList())
    }

    private fun readRow(row: DocElement, ordinal: Int, fields: List<Field>): Boolean {
        val output = linkedMapOf<String, JsonElement>()
        var completed = 0
        for ((index, field) in fields.withIndex()) {
            val path = "/fields/$index"
            if (++checks > MAX_FIELD_CHECKS) {
                diagnostics += Diagnostic(RunCode.LIMIT_REACHED, path, row = ordinal)
                break
            }
            val candidates = field.selector?.let { row.findAll(it) } ?: listOf(row)
            val failure = readField(field, candidates, output)
            if (failure != null) {
                diagnostics += Diagnostic(failure, path, candidates.size, ordinal, field.key)
                if (failure == RunCode.LIMIT_REACHED) break
            }
            if (candidates.isNotEmpty()) {
                evidence += MatchGroup(ordinal, field.key, path, candidates.size, field.type.name.lowercase())
            }
            completed++
        }
        if (completed > 0) rows += JsonObject(output)
        return completed == fields.size
    }

    private fun readField(
        field: Field,
        candidates: List<DocElement>,
        output: MutableMap<String, JsonElement>,
    ): RunCode? {
        if (candidates.size > MAX_MATCHES_PER_FIELD) return RunCode.LIMIT_REACHED
        if (field.expect == Expect.ONE && candidates.isEmpty()) return RunCode.FIELD_COUNT
        if (field.expect != Expect.MANY && candidates.size > 1) return RunCode.FIELD_COUNT
        if (field.attribute != null && candidates.any { !it.hasAttribute(field.attribute) }) {
            return RunCode.MISSING_ATTRIBUTE
        }

        // Commit a list only after every candidate has converted successfully.
        val converted = candidates.map { element ->
            if (++values > MAX_VALUES) return RunCode.LIMIT_REACHED
            val raw = if (field.attribute == null) element.text else checkNotNull(element.attribute(field.attribute))
            var size = raw.codePointCount()
            if (size > MAX_SCALAR_POINTS) return RunCode.LIMIT_REACHED
            val value = when (field.type) {
                Conversion.STRING -> JsonPrimitive(raw)
                Conversion.UINT -> JsonPrimitive(raw.unsignedValue() ?: return RunCode.INVALID_VALUE)
                Conversion.URL -> {
                    val url = links.resolve(element, checkNotNull(field.attribute), raw) ?: return RunCode.UNRESOLVED_URL
                    size = maxOf(size, url.codePointCount())
                    if (size > MAX_SCALAR_POINTS) return RunCode.LIMIT_REACHED
                    JsonPrimitive(url)
                }
            }
            points += size
            if (points > MAX_VALUE_POINTS) return RunCode.LIMIT_REACHED
            value
        }
        output[field.key] = when (field.expect) {
            Expect.ONE -> converted.single()
            Expect.OPTIONAL -> converted.singleOrNull() ?: JsonNull
            Expect.MANY -> JsonArray(converted)
        }
        return null
    }
}
