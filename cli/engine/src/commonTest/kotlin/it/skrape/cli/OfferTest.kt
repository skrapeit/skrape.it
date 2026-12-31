package it.skrape.cli

import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class OfferTest {
    private val recipe = Recipe.parse(
        """{
          "recipeVersion": 1, "selector": "main[data-offer='Schwarz – 256 GB']", "expectRows": 1,
          "fields": [{"key":"cents","css":".now","attr":"data-eur-cents","expect":"one","type":"uint"}]
        }""",
    )

    private fun offerPrice(html: String): String? {
        val result = recipe.evaluate(html)
        if (result.diagnostics.isNotEmpty()) return null
        return result.rows.single()["cents"]?.jsonPrimitive?.content
    }

    private val price = """<i class="now" data-eur-cents="49900">Offer</i>"""
    private fun row(content: String) = """<main data-offer="Schwarz – 256 GB">$content</main>"""

    @Test
    fun readsOnlyThePriceAttributeInsideTheRequestedOffer() {
        val accessory = """<i class="now" data-eur-cents="999">Accessory</i>"""
        assertEquals("49900", offerPrice(accessory + row(price)))
        assertNull(offerPrice(accessory + row("")))
    }

    @Test
    fun rejectsMissingOrDuplicateRows() {
        assertNull(offerPrice(row(price).replace("256", "128")))
        assertNull(offerPrice(row(price) + row("")))
    }

    @Test
    fun rejectsMultipleCandidatesEvenWhenOnlyOneHasAnAttribute() {
        assertNull(offerPrice(row(price + price)))
        assertNull(offerPrice(row(price + "<b class=now>49900</b>")))
    }

    @Test
    fun rejectsMissingEmptyOrMalformedAttributes() {
        assertNull(offerPrice(row("<b class=now>49900</b>")))
        assertNull(offerPrice(row(price.replace("49900", ""))))
        assertNull(offerPrice(row(price.replace("49900", "499.00"))))
    }
}
