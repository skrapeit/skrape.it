package it.skrape.core

import it.skrape.internal.parser.Parser
import it.skrape.internal.parser.nodes.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HtmlTreeConstructionTest {
    private fun parse(html: String) = Parser.htmlParser().parseInput(html, "")

    @Test
    fun keepsMarkupInOptionsAndCopiesSelectedChildren() {
        val doc = parse("<select><button><selectedcontent></button><option>X<option selected><i>Y</i></select>")
        val copy = doc.select("selectedcontent > i").first()
        assertEquals("Y", copy.text())
        assertNotSame(doc.select("option > i").first(), copy)
    }

    @Test
    fun singleSelectDefaultsToFirstEnabledOption() {
        val options = "<optgroup disabled><option>X</optgroup><optgroup><option disabled>Y<option>Z</optgroup>"
        fun selection(size: Int) = parse("<select size=$size><button><selectedcontent></button>$options</select>")
            .select("selectedcontent").single().text()

        assertEquals("Z", selection(1))
        assertEquals("", selection(2))
    }

    @Test
    fun multipleSelectCopiesOptionsWithoutScripts() {
        val content = "<!--label--><template><b>Y</b></template><svg><script>2</script></svg>"
        val options = "<option>X<script>1</script><option value='y'>$content"
        val doc = parse("<select multiple><button><selectedcontent></button>$options</select>")
        assertEquals(2, doc.select("selectedcontent > option").size)
        val copy = doc.select("selectedcontent > option[value=y]").single()
        assertEquals("label", (copy.childNode(0) as Comment).getData())
        assertEquals("Y", (copy.childNode(1) as TemplateElement).content.text())
        assertEquals(0, doc.select("selectedcontent script").size)
        assertEquals(2, doc.select("script").size)
    }

    @Test
    fun rejectsExcessiveCloningAndResetsBetweenInputs() {
        val parser = Parser.htmlParser()
        val targets = "<selectedcontent></selectedcontent>".repeat(100)
        val options = "<option>X".repeat(100)
        assertFailsWith<IllegalArgumentException> { parser.parseInput("<select multiple>$targets$options", "") }
        assertEquals("x", parser.parseInput("<p>x", "").select("p").first().text())
    }

    @Test
    fun movesNonWhitespaceTextBeforeTable() {
        val body = parse("<table> a <tr><td>cell</table>").select("body").first()
        assertEquals(" a ", (body.childNode(0) as TextNode).getWholeText())
        assertEquals("table", body.childNode(1).nodeName())
    }

    @Test
    fun retainsWhitespaceOnlyTextInTable() {
        val table = parse("<table> \t<tr><td>x").select("table").first()
        assertEquals(" \t", (table.childNode(0) as TextNode).getWholeText())
    }

    @Test
    fun closesParagraphBeforeDialog() {
        val doc = parse("<p>x<dialog>y")
        assertEquals(1, doc.select("body > dialog").size)
        assertEquals("x", doc.select("p").first().text())
    }

    @Test
    fun obsoleteMenuitemAndCommandCanHaveChildren() {
        val doc = parse("<menuitem><command>text</command></menuitem>")
        assertEquals("text", doc.select("menuitem > command").first().text())
    }

    @Test
    fun ignoresNullBeforeFrameset() {
        assertEquals(1, parse("<html>\u0000<frameset></frameset>").select("frameset").size)
    }

    @Test
    fun keepsTrailingCommentOutsideHtml() {
        val doc = parse("<body>text</body></html><!--tail-->")
        assertEquals("#comment", doc.childNode(doc.childNodeSize() - 1).nodeName())
    }

    @Test
    fun decodesLeadingLineFeedBeforeSkippingIt() {
        for (tag in listOf("pre", "listing", "textarea")) {
            val el = parse("<$tag>&#10;&#10;A</$tag>").select(tag).first()
            assertEquals("\nA", (el.childNode(0) as TextNode).getWholeText())
        }
    }

    @Test
    fun unclosedTitleKeepsMarkupAsText() {
        val doc = parse("<title>foo/title><link></head><body>X")
        assertEquals(0, doc.select("link").size)
        assertEquals("foo/title><link></head><body>X", doc.select("title").first().text())
    }

    @Test
    fun assignsNamespacesOnlyToAdjustedForeignAttributes() {
        val doc = parse("<body xlink:href=x><svg xlink:href=y xml:base=z></svg>")
        val attrs = doc.select("svg").first().attributes()
        val href = attrs.first { it.key == "xlink:href" }
        assertEquals("http://www.w3.org/1999/xlink", href.namespaceUri)
        assertEquals("href", href.localName)
        assertNull(attrs.first { it.key == "xml:base" }.namespaceUri)
        assertNull(doc.select("body").first().attributes().first { it.key == "xlink:href" }.namespaceUri)
    }

    @Test
    fun selfClosingFlagsAreLocalToEachForeignElement() {
        val parser = Parser.htmlParser()
        for (root in listOf("svg", "math")) {
            val html = "<$root><g></g></$root>"
            val expected = parse(html).outerHtml()
            parser.parseInput("<$root><g/></$root>", "")
            assertEquals(expected, parser.parseInput(html, "").outerHtml())
            val siblings = parse("<$root><g/><g></g></$root>")
            assertTrue(siblings.outerHtml().contains("</g>"))
        }
    }

    @Test
    fun wideTagsPreserveEveryDistinctAttributeAndReportDuplicates() {
        val parser = Parser.htmlParser().apply { errorLimit = 5 }
        val attrs = (1..1024).joinToString(" ") { "d$it=$it" }
        val doc = parser.parseInput("<p d1=x $attrs D1024=y><b d1=next>", "")
        val p = doc.select("p").first()
        assertEquals(1024, p.attributes().count())
        assertEquals("x", p.attr("d1"))
        assertEquals("1024", p.attr("d1024"))
        assertEquals("next", doc.select("b").first().attr("d1"))
        assertEquals(listOf("duplicate-attribute", "duplicate-attribute"), parser.errors.map { it.code })
    }

    @Test
    fun xmlConversionIsExplicitAndPreservesPairs() {
        val text = "a\u000Cb\uFFFF" + unpairedHighSurrogate() + "\uD83C\uDF10"
        assertEquals("a b\uFFFD\uFFFD\uD83C\uDF10", XmlInfoset.text(text))
        assertEquals("- - - ", XmlInfoset.comment("---"))
        assertEquals("a\u000Cb", (parse("<p>a\u000Cb").select("p").first().childNode(0) as TextNode).getWholeText())
    }

    @Test
    fun closesDefinitionThroughLongChainOfPhrasingElements() {
        val doc = parse("<dl><dd>" + "<span>".repeat(40) + "<dt>x")
        assertEquals("x", doc.select("dl > dt").first().text())
    }

    @Test
    fun searchesBeyondTheNearest256OpenElements() {
        val doc = parse("<b>" + "<span>".repeat(300) + "</b>y")
        val body = doc.select("body").first()
        assertEquals("y", (body.childNode(1) as TextNode).getWholeText())
    }

    @Test
    fun reconstructsFormattingAtDepth() {
        val doc = parse("<div>".repeat(300) + "<p><b>x</p>y")
        assertEquals(listOf("x", "y"), doc.select("b").map { it.text() })
    }

    @Test
    fun reconstructsAllDistinctActiveFormattingElements() {
        val markup = (1..20).joinToString("") { "<b id=$it>" }
        val doc = parse("<p>$markup" + "x</p>y")
        assertEquals(40, doc.select("b").size)
    }

    @Test
    fun nonBreakingSpaceBelongsToTheTagName() {
        val doc = parse("<p\u00A0>y")
        assertEquals("p\u00A0", doc.select("body").first().childNode(0).nodeName())
    }

    @Test
    fun normalizesLiteralBreaksOnly() {
        val doc = parse("<p>a\rb\r\nc\n&#13;")
        val expected = listOf("a", "b", "c", "\r").joinToString("\n")
        assertEquals(expected, (doc.select("p").first().childNode(0) as TextNode).getWholeText())
    }

    @Test
    fun repairsFormattingBeyondTheThirdAncestorWithoutReopeningClosedElements() {
        val page = htmlDocument("<b id=x><i><s><u><em><div>a</b>x</div></i>q<p>y")
        val run = page.findFirst("body > s > u > em")
        assertEquals(1, page.findAll("body > s").size)
        assertEquals("a", run.findFirst("div > b#x").text)
        assertEquals("q", run.ownText)
        assertEquals("y", run.findFirst("p").text)
    }
}
