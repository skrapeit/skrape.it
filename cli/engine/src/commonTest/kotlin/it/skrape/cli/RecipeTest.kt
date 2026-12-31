package it.skrape.cli

import it.skrape.core.extract
import it.skrape.core.htmlDocument
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.int
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RecipeTest {
    private val offer = Recipe.parse(examples.getValue("offer.json"))

    @Test
    fun keepsConflictingMatchesInOrderWithoutChoosingAValue() {
        val result = offer.evaluate(examples.getValue("d.html"))
        assertEquals(listOf("variant", "price"), result.evidence.map { it.field })
        val price = result.evidence.last()
        assertEquals(1, price.row)
        assertEquals("/fields/1", price.rule)
        assertEquals(2, price.count)
        assertEquals("uint", price.conversion)
        assertFalse("price" in result.rows.single())
        assertEquals(1, offer.evaluate(examples.getValue("a.html")).evidence.last().count)
    }

    @Test
    fun evaluatesTheContractExamplesLikeTheKotlinExtractor() {
        val records = examples.getValue("results.jsonl").lines()
        for ((index, file) in listOf("a.html", "d.html", "missing.html").withIndex()) {
            val html = examples.getValue(file)
            val expected = Json.parseToJsonElement(records[index]).jsonObject
            val kotlinRow = htmlDocument(html).findSingle("main[data-offer]").extract {
                buildMap {
                    put("variant", JsonPrimitive(attribute("data-offer")))
                    findSingleOrNull(".now")?.attribute("data-eur-cents")?.let {
                        put("price", JsonPrimitive(it.toLong()))
                    }
                }
            }

            val result = offer.evaluate(html)
            assertTrue(result.complete)
            assertEquals(expected.getValue("rows"), JsonArray(result.rows))
            assertEquals(JsonObject(kotlinRow), result.rows.single())
            assertEquals(kotlinRow.keys.toList(), result.rows.single().keys.toList())
            val diagnostics = expected.getValue("diagnostics").jsonArray.map { it.jsonObject }
            assertEquals(diagnostics.size, result.diagnostics.size)
            diagnostics.zip(result.diagnostics).forEach { (diagnostic, problem) ->
                assertEquals(diagnostic.getValue("code").jsonPrimitive.content, problem.code.name)
                assertEquals(diagnostic.getValue("row").jsonPrimitive.int, problem.row)
                assertEquals(diagnostic.getValue("field").jsonPrimitive.content, problem.field)
                assertEquals(diagnostic.getValue("matched").jsonPrimitive.int, problem.matched)
                assertEquals("/fields/1", problem.rule)
            }
        }
    }

    @Test
    fun distinguishesRowAndFieldCardinalityBeforeReadingAttributes() {
        val missing = offer.evaluate("<aside>Private content</aside>")
        assertEquals(listOf(Diagnostic(RunCode.ROW_COUNT, "/selector", 0)), missing.diagnostics)
        assertTrue(missing.rows.isEmpty())
        val duplicated = examples.getValue("a.html").repeat(2)
        assertEquals(2, offer.evaluate(duplicated).diagnostics.single().matched)

        val row = "<main data-offer=X>"
        val noPrice = offer.evaluate(row)
        assertEquals(Diagnostic(RunCode.FIELD_COUNT, "/fields/1", 0, 1, "price"), noPrice.diagnostics.single())
        val two = offer.evaluate(row + "<b class=now data-eur-cents=10></b><i class=now></i>")
        assertEquals(Diagnostic(RunCode.FIELD_COUNT, "/fields/1", 2, 1, "price"), two.diagnostics.single())
        assertFalse("price" in two.rows.single())
    }

    @Test
    fun evaluatesNonPriceRowsInParserOrderEvenWithMissingEndTags() {
        val html = """
            <a href="/external">Ignore me</a>
            <ul><li data-id=""><a href="../one"> One   post </a> <small>First</small>
                <li><a href="?id=2" class="selected">Two</a><a href="/three">Three</a>
                <li>None
        """.trimIndent()
        val base = "https://example.test/blog/recent/"
        val recipe = Recipe.parse("""
            {"recipeVersion":1,"selector":"li","expectRows":"many","fields":[
                {"key":"id","css":"","attr":"data-id","expect":"one"},
                {"key":"subtitle","css":"small","expect":"optional"},
                {"key":"titles","css":".selected, a","expect":"many"},
                {"key":"links","css":"a","attr":"href","type":"url","expect":"many"}
            ]}
        """)
        assertTrue(recipe.expectsManyRows)
        assertFalse(offer.expectsManyRows)
        val expected = htmlDocument(html, base).findAll("li").map { item ->
            item.findAll("a").map { it.absoluteUrl("href") }
        }
        val result = recipe.evaluate(html, base)
        assertEquals(expected, result.rows.map { row ->
            row.getValue("links").jsonArray.map { it.jsonPrimitive.content }
        })
        assertEquals(
            Json.parseToJsonElement("""
                [
                    {"id":"","subtitle":"First","titles":["One post"],"links":["https://example.test/blog/one"]},
                    {"subtitle":null,"titles":["Two","Three"],"links":[
                        "https://example.test/blog/recent/?id=2","https://example.test/three"]},
                    {"subtitle":null,"titles":[],"links":[]}
                ]
            """),
            JsonArray(result.rows),
        )
        assertEquals(listOf(2, 3), result.diagnostics.map { it.row })
        assertTrue(result.diagnostics.all { it.code == RunCode.MISSING_ATTRIBUTE })
        assertEquals(JsonNull, result.rows.last()["subtitle"])
        assertTrue(recipe.evaluate("").diagnostics.isEmpty())
    }

    @Test
    fun neverDropsAMissingListValueOrTreatsAMissingAttributeAsAnOptionalNode() {
        val recipe = Recipe.parse("""
            {"recipeVersion":1,"selector":"div","expectRows":1,"fields":[
                {"key":"links","css":"a","attr":"href","expect":"many"},
                {"key":"title","css":"em","attr":"title","expect":"optional"},
                {"key":"tag","css":"a","expect":"optional"},
                {"key":"text","css":"em","expect":"one"}
            ]}
        """)
        val result = recipe.evaluate("""<div><a href="/go">Go</a><a>Missing</a><em></em></div>""")
        assertEquals(mapOf("text" to JsonPrimitive("")), result.rows.single().toMap())
        assertEquals(
            listOf(
                Diagnostic(RunCode.MISSING_ATTRIBUTE, "/fields/0", 2, 1, "links"),
                Diagnostic(RunCode.MISSING_ATTRIBUTE, "/fields/1", 1, 1, "title"),
                Diagnostic(RunCode.FIELD_COUNT, "/fields/2", 2, 1, "tag"),
            ),
            result.diagnostics,
        )
    }

    @Test
    fun unsignedConversionRejectsEveryNonAsciiDigitAndOverflow() {
        fun read(value: String) = offer.evaluate(
            """<main data-offer="X"><span class="now" data-eur-cents="$value"></span></main>""",
        )

        for (invalid in listOf("", " ", "-1", "+1", "1.5", "1e2", "１２", "9007199254740992", "9".repeat(60))) {
            val result = read(invalid)
            assertEquals(RunCode.INVALID_VALUE, result.diagnostics.single().code)
            assertFalse("price" in result.rows.single())
        }
        assertEquals(JsonPrimitive(0), read("000").rows.single()["price"])
        assertEquals(JsonPrimitive(9007199254740991L), read("009007199254740991").rows.single()["price"])
    }
}
