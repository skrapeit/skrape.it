package it.skrape.cli

import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RecipeLimitsTest {
    private val recipe = Recipe.parse("""
        {"recipeVersion":1,"selector":"div","expectRows":"many","fields":[
            {"key":"name","css":"","attr":"id","expect":"one"},
            {"key":"items","css":"b","expect":"many"}
        ]}
    """)

    @Test
    fun keepsAnOfferAfterALargeEmbeddedDataBlock() {
        val html = "<script type='application/json'>" + "x".repeat(100_000) + "</script><div id=phone></div>"
        val result = recipe.evaluate(html)
        assertTrue(result.complete)
        assertEquals(JsonPrimitive("phone"), result.rows.single()["name"])
    }

    @Test
    fun refusesExcessiveInputBeforeClaimingAnExactMatchCount() {
        val formatting = "<p>" + (1..80).joinToString("") { "<b id=$it>" } + "ok</p><p>".repeat(80)
        for (html in listOf("x".repeat(DOCUMENT_BYTES + 1), "<br>".repeat(4097), "<div>".repeat(97), formatting)) {
            val result = recipe.evaluate(html)
            assertFalse(result.complete)
            assertEquals(emptyList(), result.rows)
            assertEquals(Diagnostic(RunCode.LIMIT_REACHED, ""), result.diagnostics.single())
        }
        assertFalse(recipe.evaluate("", "x".repeat(2049)).complete)
    }

    @Test
    fun retainsCompletedRowsBeforeTheRowLimit() {
        val result = recipe.evaluate((1..101).joinToString("") { "<div id=$it></div>" })
        assertFalse(result.complete)
        assertEquals(100, result.rows.size)
        assertEquals(JsonPrimitive("100"), result.rows.last()["name"])
        assertEquals(Diagnostic(RunCode.LIMIT_REACHED, "/selector", 101), result.diagnostics.single())
    }

    @Test
    fun preservesEarlierFieldsAndNeverSilentlyTruncatesListsOrScalars() {
        val html = "<div id=one></div><div id=two>" + "<b>v</b>".repeat(257) + "</div><div id=three></div>"
        val result = recipe.evaluate(html)
        assertFalse(result.complete)
        assertEquals(2, result.rows.size)
        assertEquals(mapOf("name" to JsonPrimitive("two")), result.rows.last().toMap())
        assertEquals(Diagnostic(RunCode.LIMIT_REACHED, "/fields/1", 257, 2, "items"), result.diagnostics.single())

        val emoji = "🌿".repeat(4096)
        assertTrue(recipe.evaluate("<div id=one><b>$emoji</b></div>").complete)
        val over = recipe.evaluate("<div id=one><b>ok</b><b>${emoji}x</b></div>")
        assertFalse(over.complete)
        assertFalse("items" in over.rows.single())
        assertEquals(Diagnostic(RunCode.LIMIT_REACHED, "/fields/1", 2, 1, "items"), over.diagnostics.single())
    }

    @Test
    fun accountsForRepeatedProjectionsOfTheSameValue() {
        val fields = List(17) { """{"key":"v$it","css":"","expect":"one"}""" }.joinToString()
        val repeated = Recipe.parse("""{"recipeVersion":1,"selector":"p","expectRows":1,"fields":[$fields]}""")
        val result = repeated.evaluate("<p>" + "x".repeat(4096))
        assertFalse(result.complete)
        assertEquals(16, result.rows.single().size)
        assertEquals(Diagnostic(RunCode.LIMIT_REACHED, "/fields/16", 1, 1, "v16"), result.diagnostics.single())
    }

    @Test
    fun limitsFieldChecksAndListEntriesEvenWhenTheyHaveNoText() {
        val fields = List(32) { """{"key":"v$it","css":"b","expect":"many"}""" }.joinToString()
        val many = Recipe.parse("""{"recipeVersion":1,"selector":"p","expectRows":"many","fields":[$fields]}""")
        val checks = many.evaluate("<p></p>".repeat(33))
        assertEquals(32, checks.rows.size)
        assertEquals(Diagnostic(RunCode.LIMIT_REACHED, "/fields/0", row = 33), checks.diagnostics.single())
        val values = many.evaluate("<p>" + "<b></b>".repeat(256))
        assertEquals(16, values.rows.single().size)
        assertEquals(Diagnostic(RunCode.LIMIT_REACHED, "/fields/16", 256, 1, "v16"), values.diagnostics.single())
    }
}
