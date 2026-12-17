package it.skrape.core

import it.skrape.internal.parser.Parser
import it.skrape.internal.parser.nodes.text
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue

class HtmlBrowserRegressionTest {
    @Test
    fun keepsLinkAttributesWhenRepairingFormatting() {
        val page = htmlDocument("<strong><a class=hot data-v=1 href=hi><p>..</strong>", "https://example.test/")
        val links = page.findAll("a.hot[data-v=1]")
        assertEquals(2, links.size)
        assertEquals("https://example.test/hi", links.last().absoluteUrl("href"))
        assertEquals("..", links.last().findFirst("p").text)
    }

    @Test
    fun keepsAttributesOnTheRecreatedFormattingElement() {
        val page = htmlDocument("<b data-test=original><p>one</b>two")
        assertEquals("original", page.findFirst("p > b").attribute("data-test"))
        assertEquals("one", page.findFirst("p > b").text)
    }

    @Test
    fun templateEndFormPopsThroughTheFormEvenAcrossBlocks() {
        // WHATWG in body, end tag form, parsing template contents.
        val doc = htmlDocument("<body><template><form><div></form><form>y")
        assertEquals(2, doc.findAll("template > form").size)
        assertTrue(doc.findAll("div > form").isEmpty())
    }

    @Test
    fun keepsActiveFormattingForSubsequentTextAfterTemplateForm() {
        val doc = htmlDocument("<template><form><ul><li><strong></form><form>y")
        assertEquals(2, doc.findAll("template > form").size)
        assertEquals("y", doc.findFirst("template > form > strong").text)
    }

    @Test
    fun preservesPropertiesAcrossRepeatedReads() {
        val page = htmlDocument("<main><a id=x class=hot href=one data-v=1>One</a><a href=two>Two</a></main>")
        val link = page.findFirst("a")
        assertEquals("One", link.text)
        assertEquals(listOf("one", "two"), page.eachHref)
        assertEquals("hot", link.className)
        assertEquals("x", link.id)
        assertEquals("1", link.dataAttributes["data-v"])
        assertEquals("main", link.parent.tagName)
        assertSame(page.allElements, page.allElements)
        assertSame(link.attributes, link.attributes)
        assertSame(link.parents, link.parents)
        assertSame(link.siblings, link.siblings)
        assertEquals("Two", link.siblings.single().text)
    }

    @Test
    fun defaultsToUnconvertedHtml() {
        val html = "<p>a\u000Cb\uFFFF<!-- foo -- bar -->"
        assertEquals("a\u000Cb\uFFFF", htmlDocument(html).findFirst("p").wholeText)
        assertTrue(htmlDocument(html).outerHtml.contains("<!-- foo -- bar -->"))
        val adapted = htmlDocumentWithXmlCharacters(html)
        assertEquals("a b\uFFFD", adapted.findFirst("p").wholeText)
        assertTrue(adapted.outerHtml.contains("<!-- foo - - bar -->"))
    }

    @Test
    fun adaptsCharactersAfterTokenizationAndIncludesTemplates() {
        val html = "<template><a b=''\u000Cc='' title='one&#12;two' href='a'>x\uFFFF</a></template>"
        val doc = htmlDocumentWithXmlCharacters(html, "https://example.test/")
        val link = doc.findSingle("template a")
        assertEquals("", link.attribute("b"))
        assertEquals("", link.attribute("c"))
        assertEquals("one two", link.attribute("title"))
        assertEquals("x\uFFFD", link.wholeText)
        assertEquals("https://example.test/a", link.absoluteUrl("href"))
    }

    @Test
    fun keepsSourceCharactersAndNormalizesOnlyInvalidXmlCharacters() {
        val input = "<p>🌐" + unpairedHighSurrogate() + '\u0001' + "&#13;\t\n"
        val adapted = htmlDocumentWithXmlCharacters(input)
        val expected = "🌐" + "\uFFFD\uFFFD" + "\r\t\n"
        assertEquals(expected, adapted.findFirst("p").wholeText)
    }

    @Test
    fun stopsExcessiveFormattingCopiesAndRecovers() {
        val parser = Parser.htmlParser()
        val markup = "<p>" + (1..80).joinToString("") { "<b id=$it>" } + "ok</p><p>".repeat(80)
        val error = assertFailsWith<IllegalArgumentException> { parser.parseInput(markup, "") }
        assertTrue(error.message.orEmpty().contains("copy budget"))
        assertEquals("ok", parser.parseInput("<p>ok", "").text())
    }

    @Test
    fun keepsIndicesAfterReparentingAndTemplateTransfer() {
        val doc = htmlDocument("<template><table>start<b>bold</b><tr><td>end</table><span>tail</span></template>")
        val children = doc.findFirst("template").children
        assertEquals(listOf("b", "table", "span"), children.map { it.tagName })
        assertEquals(listOf("table", "span"), children.first().siblings.map { it.tagName })
        assertEquals("end", children[1].findFirst("td").text)
    }
}
