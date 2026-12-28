package it.skrape.cli

import it.skrape.core.htmlDocument
import it.skrape.selects.Doc
import it.skrape.selects.DocElement
import kotlinx.serialization.json.*

public const val INSPECT_COUNT: Int = 24
public const val INSPECT_BYTES: Int = 16384

// Emit only known selectors. No page-provided class, identifier or free-form instruction becomes output.
private val rows = listOf("[data-sku]", "[data-offer]", "article", "li", "tbody tr", "tr", "[itemtype]")
private val fields = listOf(
    "[data-eur-cents]", "[itemprop=price]", ".price", ".now", "#price", "del", "s",
    "time[datetime]", "td", "th", "h1", "h2", "h3", "a[href]",
)
private val sensitive = setOf("form", "input", "select", "option", "textarea", "button", "template", "noscript", "style", "output", "datalist")
private val decimal = Regex("""[0-9]{1,10}([.][0-9]{1,2})?""")
private val date = Regex("""[0-9]{4}-[0-9]{2}-[0-9]{2}([T ][0-9]{2}:[0-9]{2})?""")
private const val JSON_LD = "script[type='application/ld+json']"

/** Suggest selectors over inert markup. Counts are exact, excerpts are untrusted and may be absent. */
public fun inspectDocument(html: String, sku: String?, limit: Int, maxBytes: Int): JsonObject {
    require(limit in 1..INSPECT_COUNT && maxBytes in 256..INSPECT_BYTES)
    val inputBytes = html.encodeToByteArray().size
    val inspection = Inspection(inputBytes, limit, maxBytes)
    if (inputBytes > 65536) return inspection.result(incomplete = true)
    val document = try {
        htmlDocument(html)
    } catch (_: IllegalArgumentException) {
        return inspection.result(incomplete = true)
    }
    if (!document.withinBudget()) return inspection.result(incomplete = true)
    return inspection.scan(document, sku)
}

private class Inspection(private val bytes: Int, private val count: Int, private val maxBytes: Int) {
    private val suggestions = mutableListOf<JsonObject>()
    private var incomplete = false
    private var conflict = false

    fun result(incomplete: Boolean = this.incomplete): JsonObject = buildJsonObject {
        put("inspectionVersion", 1)
        put("inputBytes", bytes)
        put("untrusted", true)
        put("priceConflict", conflict)
        put("incomplete", incomplete)
        put("candidates", JsonArray(suggestions.toList()))
    }

    fun scan(document: Doc, sku: String?): JsonObject {
        val prices = mutableSetOf<Long>()
        val shortlist = mutableListOf<JsonObject>()
        for (selector in rows + fields) {
            val matches = document.findAll(selector)
            if (matches.isEmpty() || matches.any { it.privateContext() }) continue
            if (selector in rows && matches.size < 2 && !selector.startsWith("[")) continue
            if (selector == "[data-eur-cents]") {
                for (match in matches) {
                    if (match.matchesSku(sku) && !match.stale()) match.cents()?.let(prices::add)
                }
            }
            shortlist += buildJsonObject {
                put("kind", if (selector in rows) "row" else "field")
                put("selector", selector)
                put("matched", matches.size)
                if (matches.size == 1) {
                    val node = matches.single()
                    if (node.matchesSku(sku)) put("selected", true)
                    if (node.stale()) put("stale", true)
                    node.excerpt()?.let { put("excerpt", it) }
                }
            }
        }
        conflict = prices.size > 1
        val scripts = document.findAll(JSON_LD)
        if (scripts.size > 8) incomplete = true
        for ((index, script) in scripts.take(8).withIndex()) {
            if (script.privateContext()) continue
            val product = try {
                readDefinition(script.textContent)
            } catch (_: DefinitionException) {
                incomplete = true
                continue
            }
            if (product["@type"] != JsonPrimitive("Product")) continue
            val variant = (product["sku"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            val offer = product["offers"] as? JsonObject
            val value = (offer?.get("price") as? JsonPrimitive)?.content?.takeIf(decimal::matches)
            val relation = when {
                sku == null || variant.isNullOrBlank() -> "unknown"
                variant == sku -> "selected"
                else -> "different"
            }
            val comparable = relation == "selected" && value != null && offer["priceCurrency"] == JsonPrimitive("EUR")
            val differs = comparable && prices.any { it != value.euroCents() }
            if (differs) conflict = true
            shortlist += buildJsonObject {
                put("kind", "metadata")
                put("selector", JSON_LD)
                put("matched", scripts.size)
                put("index", index + 1)
                put("variant", relation)
                put("conflict", differs)
                if (value != null) put("excerpt", value)
            }
        }
        for (suggestion in shortlist) {
            if (suggestions.size == count) {
                incomplete = true
                break
            }
            suggestions += suggestion
            if (result().toString().encodeToByteArray().size + 1 > maxBytes) {
                suggestions.removeAt(suggestions.lastIndex)
                incomplete = true
                break
            }
        }
        return result()
    }
}

private fun DocElement.privateContext(): Boolean = (listOf(this) + parents).any {
    it.tagName in sensitive || it.hasAttribute("hidden") || it.hasAttribute("contenteditable") ||
        it.attribute("aria-hidden").equals("true", ignoreCase = true) || it.hasAttribute("form")
}

private fun DocElement.stale(): Boolean = (listOf(this) + parents).any {
    it.tagName == "del" || it.tagName == "s" || it.hasAttribute("data-stale")
}

private fun DocElement.matchesSku(sku: String?): Boolean {
    if (sku == null) return false
    val identifiers = (listOf(this) + parents).flatMap {
        listOfNotNull(it.attribute("data-sku"), it.attribute("data-offer"))
    }
    return identifiers.isNotEmpty() && identifiers.all { it == sku }
}

private fun DocElement.cents(): Long? =
    attribute("data-eur-cents")?.takeIf { it.length in 1..12 }?.unsignedValue()

private fun DocElement.excerpt(): String? {
    if (hasAttribute("data-eur-cents")) return cents()?.toString()
    if (tagName == "time") return attribute("datetime")?.takeIf(date::matches)
    return ownText.takeIf { decimal.matches(it) || date.matches(it) }
}

private fun String.euroCents(): Long =
    substringBefore('.').toLong() * 100 + substringAfter('.', "").padEnd(2, '0').toLong()
