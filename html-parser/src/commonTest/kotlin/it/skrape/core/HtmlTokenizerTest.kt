package it.skrape.core

import it.skrape.internal.parser.HtmlTreeBuilder
import it.skrape.internal.parser.Parser
import it.skrape.internal.parser.Token
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HtmlTokenizerTest {
    @Test
    fun foldsAsciiOnlyAndKeepsTheFirstAttribute() {
        val tag = first("<MÄP A=One a=Two Ä=x ä=y>").asStartTag()
        assertEquals("mÄp", tag.name())
        assertEquals(listOf("a" to "One", "Ä" to "x", "ä" to "y"), tag.attributes?.map { it.key to it.value })
        assertEquals("xmp", first("</XmP>").asEndTag().name())
    }

    @Test
    fun keepsNonWhitespaceControlsInAttributeNames() {
        val tag = first("<a a \u0000 \u000B b\u001F>").asStartTag()
        assertEquals(listOf("a", "\uFFFD", "\u000B", "b\u001F"), tag.attributes?.map { it.key })
    }

    @Test
    fun keepsDashAndReplacesNullsInComments() {
        assertEquals("-x", first("<!---x").asComment().getData())
        assertEquals("-\uFFFD", first("<!---\u0000").asComment().getData())
        assertEquals("1\uFFFD", first("</1\u0000>").asComment().getData())
        assertEquals("!\uFFFD", first("<!!\u0000>").asComment().getData())
    }

    @Test
    fun distinguishesEndOfInputFromNoncharacters() {
        assertEquals("\uFFFFa", first("\uFFFFa").asCharacter().toString())
        assertEquals("x\uFFFF", first("<!--x\uFFFF-->").asComment().getData())
        assertEquals("\uFFFF", first("<a x=\uFFFF>").asStartTag().attributes?.first()?.value)
        assertTrue(first("<a x =").isEOF())
    }

    @Test
    fun normalizesLiteralLineEndingsBeforeResolvingReferences() {
        assertEquals("a\nb", first("a\r\nb").asCharacter().toString())
        assertEquals("\n\n", first("\r\r").asCharacter().toString())
        assertEquals("\r", first("&#13;").asCharacter().toString())
        assertEquals("x\ny", first("<a b='x\ry'>").asStartTag().attributes?.first()?.value)
    }

    @Test
    fun usesTheCurrentNamespaceForCdata() {
        assertEquals("[CDATA[abc]]", first("<![CDATA[abc]]>").asComment().getData())
        assertEquals("a<b", htmlDocument("<svg><g><![CDATA[a<b]]></g></svg>").findFirst("g").wholeText)
        assertEquals("a<b", xmlDocument("<g><![CDATA[a<b]]></g>").findFirst("g").wholeText)
    }

    @Test
    fun recognizesProcessingInstructionsAndDiscardsIncompleteOnes() {
        assertEquals("ProcessingInstruction", first("<?test?>").type.name)
        assertTrue(htmlDocument("<?Foo_2   bar??>").outerHtml.startsWith("<?Foo_2 bar??>"))
        assertTrue(first("<?pending x?").isEOF())
        assertTrue(first("<?").isEOF())
    }

    @Test
    fun fallsBackToCommentsForReservedOrInvalidTargets() {
        assertEquals("?XmL data?", first("<?XmL data?>").asComment().getData())
        assertEquals("?xml-stylesheet x", first("<?xml-stylesheet x>").asComment().getData())
        assertEquals("?bad.target", first("<?bad.target>").asComment().getData())
        assertEquals("?\uFFFD", first("<?\u0000>").asComment().getData())
    }

    @Test
    fun restoresForeignNamesOnlyWhenBuildingTheTree() {
        assertEquals("foreignobject", first("<foreignObject>").asStartTag().name())
        val svg = htmlDocument("<svg viewbox='0 0 1 1'><foreignobject><p>x</p></foreignobject></svg>")
        assertTrue(svg.outerHtml.contains("viewBox="), svg.outerHtml)
        assertTrue(svg.outerHtml.contains("<foreignObject>"), svg.outerHtml)
        val math = htmlDocument("<math definitionurl='a'></math>")
        assertTrue(math.outerHtml.contains("definitionURL="), math.outerHtml)
    }

    private fun first(input: String): Token {
        val builder = HtmlTreeBuilder()
        builder.initialiseParse(input, "", Parser(builder))
        return try {
            checkNotNull(builder.tokeniser).read()
        } finally {
            builder.completeParse()
        }
    }
}
