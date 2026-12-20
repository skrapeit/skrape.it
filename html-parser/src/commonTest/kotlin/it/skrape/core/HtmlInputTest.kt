package it.skrape.core

import it.skrape.internal.parser.Parser
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HtmlInputTest {
    private val crlf = "\r\n"
    private val lf = "\n"

    @Test
    fun compactsMixedLineEndingsWithoutExposingTheUnusedTail() {
        val novel = "Книга 🍐${crlf}Teil\r$crlf".repeat(4096)
        assertEquals("Книга 🍐${lf}Teil$lf$lf".repeat(4096) + lf, htmlDocument("<p>$novel\r").findFirst("p").wholeText)
    }

    @Test
    fun normalizesAcrossTokensButPreservesReferences() {
        val html = "<pre>${crlf}foo&#13;${crlf}bar</pre>\r<style>a\rb</style><p title='a${crlf}b&#13;'>A</p>"
        val doc = htmlDocument(html)
        assertEquals("foo\r\nbar", doc.findFirst("pre").wholeText)
        assertTrue("a\nb" in doc.findFirst("style").outerHtml)
        assertEquals("a\nb\r", doc.findFirst("p").attribute("title"))
    }

    @Test
    fun keepsDiagnosticPositionsAndResetsBetweenInputs() {
        val parser = Parser.htmlParser().apply { errorLimit = 8 }
        parser.parseInput("<p>${crlf}🍐\rA&#0;${crlf}<a a a>", "")
        val errors = parser.errors
        assertEquals(listOf("null-character-reference", "duplicate-attribute"), errors.map { it.code })
        parser.parseInput("<p>${lf}🍐${lf}A&#0;${lf}<a a a>", "")
        assertEquals(errors, parser.errors)
        parser.parseInput("<p>fresh", "")
        assertTrue(parser.errors.isEmpty())
    }

    @Test
    fun directTransitionsAndDiagnosticStepsBuildTheSameTree() {
        val tracked = Parser.htmlParser().apply { errorLimit = 64 }
        val fast = Parser.htmlParser()
        val inputs = listOf(
            "abc<em a='&amp;' b=\"&#x1F350;\" c=unquoted>xy</em>z",
            "<p A='1'a='2' broken?=x null=\u0000 data-'x'>X\u0000Y</p>",
            "a<b\n id = $crlf'x' disabled>two</b><i x='unterminated",
            "<svg><g><title>ok</title></svg><p>x</p>",
            "<math><mi><b title='a&amp;b'>x</b></mi></math>",
            "<input " + "checked ".repeat(2048) + "value='ok'>",
        )
        for (input in inputs) {
            val expected = tracked.parseInput(input, "").outerHtml()
            assertEquals(expected, fast.parseInput(input, "").outerHtml())
        }
        assertTrue(tracked.errors.any { it.code == "duplicate-attribute" })
    }

    @Test
    fun legacyAndMultiCodePointReferencesRespectAttributeBoundaries() {
        val references = "&notit; &not= &amp &NotEqualTilde; &#x1F350; &#99999999999999999999999;"
        val p = htmlDocument("<p title='$references'>$references</p>").findFirst("p")
        assertEquals("&notit; &not= & \u2242\u0338 🍐 �", p.attribute("title"))
        assertEquals("¬it; ¬= & \u2242\u0338 🍐 �", p.wholeText)
    }

    @Test
    fun leavesXmlInputUntouched() {
        assertEquals("a\r\nb\rc", xmlDocument("<x>a\r\nb\rc</x>").findFirst("x").wholeText)
    }
}
