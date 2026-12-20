package it.skrape.core

import it.skrape.internal.parser.HtmlTreeBuilder
import it.skrape.internal.parser.Parser
import it.skrape.internal.parser.Token
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class HtmlTokenizerTest {
    @Test
    fun foldsAsciiOnlyAndKeepsTheFirstAttribute() {
        val tag = assertIs<Token.StartTag>(first("<MÄP A=One a=Two Ä=x ä=y>"))
        assertEquals("mÄp", tag.name)
        assertEquals(listOf("a" to "One", "Ä" to "x", "ä" to "y"), tag.attributes?.map { it.key to it.value })
        assertEquals("xmp", assertIs<Token.EndTag>(first("</XmP>")).name)
    }

    @Test
    fun keepsNonWhitespaceControlsInAttributeNames() {
        val tag = assertIs<Token.StartTag>(first("<a a \u0000 \u000B b\u001F>"))
        assertEquals(listOf("a", "\uFFFD", "\u000B", "b\u001F"), tag.attributes?.map { it.key })
    }

    @Test
    fun keepsDashAndReplacesNullsInComments() {
        assertEquals("-x", assertIs<Token.Comment>(first("<!---x")).getData())
        assertEquals("-\uFFFD", assertIs<Token.Comment>(first("<!---\u0000")).getData())
        assertEquals("1\uFFFD", assertIs<Token.Comment>(first("</1\u0000>")).getData())
        assertEquals("!\uFFFD", assertIs<Token.Comment>(first("<!!\u0000>")).getData())
    }

    @Test
    fun distinguishesEndOfInputFromNoncharacters() {
        assertEquals("\uFFFFa", assertIs<Token.Character>(first("\uFFFFa")).toString())
        assertEquals("x\uFFFF", assertIs<Token.Comment>(first("<!--x\uFFFF-->")).getData())
        assertEquals("\uFFFF", assertIs<Token.StartTag>(first("<a x=\uFFFF>")).attributes?.first()?.value)
        assertTrue(first("<a x =") is Token.EOF)
    }

    @Test
    fun normalizesLiteralLineEndingsBeforeResolvingReferences() {
        assertEquals("a\nb", assertIs<Token.Character>(first("a\r\nb")).toString())
        assertEquals("\n\n", assertIs<Token.Character>(first("\r\r")).toString())
        assertEquals("\r", assertIs<Token.Character>(first("&#13;")).toString())
        assertEquals("x\ny", assertIs<Token.StartTag>(first("<a b='x\ry'>")).attributes?.first()?.value)
    }

    @Test
    fun usesTheCurrentNamespaceForCdata() {
        assertEquals("[CDATA[abc]]", assertIs<Token.Comment>(first("<![CDATA[abc]]>")).getData())
        assertEquals("a<b", htmlDocument("<svg><g><![CDATA[a<b]]></g></svg>").findFirst("g").wholeText)
        assertEquals("a<b", xmlDocument("<g><![CDATA[a<b]]></g>").findFirst("g").wholeText)
    }

    @Test
    fun recognizesProcessingInstructionsAndDiscardsIncompleteOnes() {
        assertIs<Token.ProcessingInstruction>(first("<?test?>"))
        assertTrue(htmlDocument("<?Foo_2   bar??>").outerHtml.startsWith("<?Foo_2 bar??>"))
        assertTrue(first("<?pending x?") is Token.EOF)
        assertTrue(first("<?") is Token.EOF)
    }

    @Test
    fun fallsBackToCommentsForReservedOrInvalidTargets() {
        assertEquals("?XmL data?", assertIs<Token.Comment>(first("<?XmL data?>")).getData())
        assertEquals("?xml-stylesheet x", assertIs<Token.Comment>(first("<?xml-stylesheet x>")).getData())
        assertEquals("?bad.target", assertIs<Token.Comment>(first("<?bad.target>")).getData())
        assertEquals("?\uFFFD", assertIs<Token.Comment>(first("<?\u0000>")).getData())
    }

    @Test
    fun restoresForeignNamesOnlyWhenBuildingTheTree() {
        assertEquals("foreignobject", assertIs<Token.StartTag>(first("<foreignObject>")).name)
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
            builder.tokeniser.read()
        } finally {
            builder.completeParse()
        }
    }
}
