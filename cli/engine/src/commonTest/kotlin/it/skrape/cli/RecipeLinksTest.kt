package it.skrape.cli

import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class RecipeLinksTest {
    private val recipe = Recipe.parse("""
        {"recipeVersion":1,"selector":"article","expectRows":1,"fields":[
            {"key":"ref","css":"a","attr":"href","expect":"one"},
            {"key":"page","css":"a","attr":"href","expect":"one","type":"url"}
        ]}
    """)

    private fun evaluate(url: String, base: String? = null, prefix: String = ""): Evaluation =
        recipe.evaluate("""$prefix<article><a href="$url">Link</a></article>""", base)

    @Test
    fun onlyResolvesWhenAskedAndUsesTheSuppliedEffectiveBase() {
        val embedded = """<base href="https://unrelated.test/">"""
        val relative = "../post?x=1&amp;y=2#title"
        val base = "https://example.test/a/new/index.html"
        for (prefix in listOf("", embedded)) {
            val row = evaluate(relative, base, prefix).rows.single()
            assertEquals(JsonPrimitive("../post?x=1&y=2#title"), row["ref"])
            assertEquals(JsonPrimitive("https://example.test/a/post?x=1&y=2#title"), row["page"])
            assertEquals(RunCode.UNRESOLVED_URL, evaluate(relative, prefix = prefix).diagnostics.single().code)
        }
        assertEquals(JsonPrimitive("https://cdn.test/js"), evaluate("//cdn.test/js", base).rows.single()["page"])
    }

    @Test
    fun acceptsAbsoluteHttpLinksWithoutABase() {
        for (url in listOf("https://example.test/a", "http://127.0.0.1:8000/", "http://[::1]:8080/x?y=z")) {
            assertEquals(JsonPrimitive(url), evaluate(url).rows.single()["page"])
        }
    }

    @Test
    fun checksTheResolvedSizeOfAnImageSource() {
        val images = Recipe.parse("""
            {"recipeVersion":1,"selector":"img","expectRows":1,"fields":[
                {"key":"image","css":"","attr":"src","expect":"one","type":"url"}
            ]}
        """)
        val base = "https://example.test/"
        assertEquals(JsonPrimitive(base + "p.png"), images.evaluate("<img src=p.png>", base).rows.single()["image"])
        val large = images.evaluate("<img src=" + "a".repeat(4096) + ">", base)
        assertEquals(RunCode.LIMIT_REACHED, large.diagnostics.single().code)
        assertFalse(large.complete)
    }

    @Test
    fun refusesBlankUnsafeAndMalformedAddressesWithoutIncludingThemInDiagnostics() {
        val invalid = listOf(
            "", "  ", "https://", "https:///empty", "https://x:65536/", "https://x:bad/",
            "https://x/a%xx", "http://[::::]/", "https://bad host/", "https://999.1.1.1/",
            "https://username:secret@x/", "//user@x/path", "data:text/html,test", "javascript:void(0)",
            "file:///etc/hosts", "http:\\path", "https://x/\nsecret",
        )
        for (bad in invalid) {
            val result = evaluate(bad, "https://example.test/")
            assertEquals(
                Diagnostic(RunCode.UNRESOLVED_URL, "/fields/1", 1, 1, "page"),
                result.diagnostics.singleOrNull(),
                bad,
            )
            assertFalse("page" in result.rows.single())
        }
        assertEquals(RunCode.UNRESOLVED_URL, evaluate("go", "https://me@x/").diagnostics.single().code)
    }
}
