package it.skrape.consumer

import it.skrape.core.JsonLdBlock
import it.skrape.core.extract
import it.skrape.core.htmlDocument
import it.skrape.core.jsonLdBlocks
import it.skrape.selects.DocElement
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PublishedJsonLdTest {
    // Same page as CLI InspectionTest (#415). The selected price is the bold amount in main.
    private val page = """
        <aside data-sku="other"><em data-eur-cents="999">9.99</em></aside>
        <main data-sku="sku"><del data-eur-cents="39900">399</del><b data-eur-cents="49900">499</b></main>
        <script type="application/ld+json">
          {"@type":"Product","sku":"sku","offers":{"price":"489.00","priceCurrency":"EUR"}}
        </script>
    """.trimIndent()

    @Test
    fun keepsConflictingAndAgreeingOffersFromTheSamePage() {
        val report = compareOffers(page + """
            <script type="application/ld+json">
              [
                {"@type":"Product","sku":"other","offers":{"price":"9.99","priceCurrency":"EUR"}},
                {"@type":"Product","sku":"sku","offers":{"priceCurrency":"EUR"}},
                {"@context":"https://example.invalid/context","@graph":[
                  {"@type":"Unknown","sku":"sku","offers":{"price":"1.00","priceCurrency":"EUR"}},
                  {"@type":"Product","sku":"sku","offers":{"price":"499.00","priceCurrency":"EUR"}}
                ]}
              ]
            </script>
        """.trimIndent())

        val stale = ProductOffer("sku", 48_900, scriptIndex = 0)
        val agreeing = ProductOffer("sku", 49_900, scriptIndex = 1)
        assertEquals(49_900L, report.visibleCents)
        assertEquals(listOf(stale, agreeing), report.matching)
        assertEquals(listOf(stale), report.conflicts)
    }

    @Test
    fun requiresConsistentIdentifiersAndEuroPrices() {
        for (different in listOf(
            page.replace("EUR", "USD"),
            page.replace("489.00", "489.009"),
            page.replace(""""sku":"sku"""", """"sku":"other""""),
            page.replace(""""sku":"sku",""", ""),
            page.replace(""""price":""", """"sku":"other","price":"""),
            page.replace(""""price":""", """"itemOffered":{"sku":"other"},"price":"""),
        )) {
            val report = compareOffers(different)
            assertTrue(report.rejected.isEmpty())
            assertTrue(report.matching.isEmpty())
        }
    }

    @Test
    fun requiresAnUnambiguousCurrentPriceForTheSelectedSku() {
        for (different in listOf(
            page.replace("<b ", "<b aria-hidden='true' "),
            page.replace("<b ", "<b data-sku='other' "),
            page.replace("<main", "<article data-offer='other'><main"),
            page.replace("<main ", "<main hidden "),
            page.replace("<b ", "<del><b ").replace("</b>", "</b></del>"),
            page.replace("<b ", "<b data-stale "),
            page.replace("</main>", "<b data-eur-cents='50000'>500</b></main>"),
        )) {
            val report = compareOffers(different)
            assertNull(report.visibleCents)
            assertTrue(report.conflicts.isEmpty())
        }
    }

    @Test
    fun retainsRejectedBlocksAndDecodesLaterProducts() {
        val deep = "[".repeat(17) + "]".repeat(17)
        val broken = """<script type="application/ld+json">{bad</script>"""
        val tooDeep = """<script type="application/ld+json">$deep</script>"""
        val report = compareOffers(broken + tooDeep + page.replace("489.00", "499.00"))

        assertEquals(listOf(0, 1), report.rejected.map { it.scriptIndex })
        assertEquals(listOf("{bad", deep), report.rejected.map { it.raw })
        assertEquals(listOf(ProductOffer("sku", 49_900, scriptIndex = 2)), report.matching)
        assertTrue(report.conflicts.isEmpty())
    }
}

private data class ProductOffer(val sku: String, val eurCents: Long, val scriptIndex: Int)

private class PriceReport(
    val visibleCents: Long?,
    val matching: List<ProductOffer>,
    val rejected: List<JsonLdBlock>,
) {
    val conflicts = if (visibleCents == null) emptyList() else matching.filter { it.eurCents != visibleCents }
}

private fun compareOffers(html: String): PriceReport {
    val page = htmlDocument(html)
    val selected = page.findSingle("main[data-sku]")
    val sku = requireNotNull(selected.attribute("data-sku")?.takeIf { it.isNotBlank() })
    val price = selected.findAll("b[data-eur-cents]").filter { it.isCurrentPriceFor(sku) }.singleOrNull()
    val visibleCents = price?.attribute("data-eur-cents")?.takeIf { it.all { c -> c in '0'..'9' } }?.toLongOrNull()
    val matching = mutableListOf<ProductOffer>()
    val rejected = mutableListOf<JsonLdBlock>()
    for (block in page.extract(jsonLdBlocks)) {
        val root = try {
            block.decode(maxLength = 16_384, maxDepth = 16, decoder = Json::parseToJsonElement)
        } catch (_: IllegalArgumentException) {
            rejected += block
            continue
        }
        for (entity in root.entities()) {
            val offer = entity.productOffer(block.scriptIndex) ?: continue
            if (offer.sku == sku) matching += offer
        }
    }
    return PriceReport(visibleCents, matching, rejected)
}

private val excludedPriceTags = setOf("del", "s", "template", "noscript")

// The shop identifies the selected variant on main. A more local identifier must agree.
private fun DocElement.isCurrentPriceFor(sku: String): Boolean = (listOf(this) + parents).none { node ->
    node.tagName in excludedPriceTags ||
        node.hasAttribute("hidden") || node.hasAttribute("data-stale") ||
        node.attribute("aria-hidden").equals("true", ignoreCase = true) ||
        listOfNotNull(node.attribute("data-sku"), node.attribute("data-offer")).any { it != sku }
}

// Inspect the root objects and one level of @graph. Leave @context and references untouched.
private fun JsonElement.entities(): List<JsonObject> {
    val roots = if (this is JsonArray) filterIsInstance<JsonObject>() else listOfNotNull(this as? JsonObject)
    return roots.flatMap { listOf(it) + (it["@graph"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>() }
}

// This shop uses a single offer object and decimal strings with exactly two fractional digits.
private val euroPrice = Regex("""[0-9]+\.[0-9]{2}""")

private fun JsonObject.productOffer(scriptIndex: Int): ProductOffer? {
    if (this["@type"] != JsonPrimitive("Product")) return null
    val sku = this["sku"] as? JsonPrimitive ?: return null
    if (!sku.isString || sku.content.isBlank()) return null
    val offer = this["offers"] as? JsonObject ?: return null
    if ("@type" in offer && offer["@type"] != JsonPrimitive("Offer")) return null
    val item = offer["itemOffered"] as? JsonObject
    if ("itemOffered" in offer && item == null) return null
    if (listOfNotNull(offer["sku"], item?.get("sku")).any { it != sku }) return null
    if (offer["priceCurrency"] != JsonPrimitive("EUR")) return null
    val price = offer["price"] as? JsonPrimitive ?: return null
    if (!price.isString || !euroPrice.matches(price.content)) return null
    val cents = price.content.replace(".", "").toLongOrNull() ?: return null
    return ProductOffer(sku.content, cents, scriptIndex)
}
