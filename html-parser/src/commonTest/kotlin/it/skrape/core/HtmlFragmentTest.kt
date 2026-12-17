package it.skrape.core

import it.skrape.internal.parser.nodes.Element
import it.skrape.internal.parser.nodes.TextNode
import it.skrape.internal.parser.HtmlParseError
import it.skrape.internal.parser.Parser
import it.skrape.internal.parser.Tag
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class HtmlFragmentTest {
    private fun fragment(context: String, input: String) =
        Parser.htmlParser().parseFragmentInput(input, Element(context), "")

    @Test
    fun tableContextIsOutsideTheStack() {
        val nodes = fragment("table", "</table><a><tr>")
        assertEquals(listOf("a", "tbody"), nodes.map { it.nodeName() })
        assertEquals("tr", nodes.last().childNode(0).nodeName())
    }

    @Test
    fun closingTagsCannotPopTheContext() {
        assertEquals("td", fragment("tr", "</tr><td>").single().nodeName())
        assertEquals("col", fragment("colgroup", "</colgroup><col>").single().nodeName())
        assertEquals("a", fragment("tbody", "<caption><a>").single().nodeName())
        val nested = fragment("caption", "<span></caption><span>").single()
        assertEquals("span", nested.childNode(0).nodeName())
    }

    @Test
    fun ignoresInvalidFramesetAndPreservesCommentsAfterBody() {
        assertEquals("span", fragment("div", "<span><frameset>").single().nodeName())
        assertEquals(listOf("head", "body", "#comment"), fragment("html", "</html><!--abc-->").map { it.nodeName() })
    }

    @Test
    fun selectDistinguishesInputAndTextarea() {
        assertEquals("option", fragment("select", "<input><option>").single().nodeName())
        val area = fragment("select", "<textarea><option>").single()
        assertEquals("textarea", area.nodeName())
        assertEquals("<option>", (area.childNode(0) as TextNode).getWholeText())
    }

    @Test
    fun selectFragmentAllowsMarkupInsideOptions() {
        val option = fragment("select", "<select><option><span>custom").single()
        assertEquals("option", option.nodeName())
        assertEquals("span", option.childNode(0).nodeName())
    }

    @Test
    fun respectsForeignContextWithoutMutatingIt() {
        val parser = Parser.htmlParser()
        val path = Element(Tag("path", Parser.NAMESPACE_SVG), "")
        val child = parser.parseFragmentInput("<g/>", path, "").single() as Element
        assertEquals(Parser.NAMESPACE_SVG, child.tag().namespace())
        assertEquals(0, path.childNodeSize())
        val html = parser.parseFragmentInput("<g/>", Element("div"), "").single() as Element
        assertEquals(Parser.NAMESPACE_HTML, html.tag().namespace())
    }

    @Test
    fun exitsForeignContentAtHtmlTags() {
        val nodes = fragment("div", "<svg><g><p>text")
        assertEquals(listOf("svg", "p"), nodes.map { it.nodeName() })
    }

    @Test
    fun scriptingChangesNoscriptWithoutRunningScripts() {
        val parser = Parser.htmlParser()
        val page = "<body><noscript><b>fallback</b></noscript><script>document.write('<i>test</i>')</script>"
        assertEquals(1, parser.parseInput(page, "").select("noscript > b").size)
        parser.scriptingEnabled = true
        val doc = parser.parseInput(page, "")
        assertEquals(0, doc.select("b, i").size)
        assertEquals("<b>fallback</b>", doc.select("noscript").first().text())
        assertEquals(0, parser.parseInput("<head><noscript><meta></noscript>", "").select("meta").size)
    }

    @Test
    fun noscriptFragmentRespectsScriptingMode() {
        val parser = Parser.htmlParser()
        val ctx = Element("noscript")
        assertEquals("em", parser.parseFragmentInput("<em>x", ctx, "").single().nodeName())
        parser.scriptingEnabled = true
        val node = parser.parseFragmentInput("<em>x", ctx, "").single()
        assertEquals("<em>x", (node as TextNode).getWholeText())
    }

    @Test
    fun diagnosticsAreOptionalBoundedAndResetForEachParse() {
        val parser = Parser.htmlParser()
        parser.parseInput("&#0;", "")
        assertTrue(parser.errors.isEmpty())
        assertFailsWith<IllegalArgumentException> { parser.errorLimit = -1 }
        parser.errorLimit = 1
        parser.parseInput("&#0;&#0;", "")
        val first = parser.errors
        assertEquals(listOf(HtmlParseError("null-character-reference", 1, 5)), first)
        parser.parseInput("<p>valid", "")
        assertTrue(parser.errors.isEmpty())
        assertEquals(1, first.size)
    }

    @Test
    fun countsUtf16ColumnsAfterLineEndingNormalization() {
        val parser = Parser.htmlParser().apply { errorLimit = 10 }
        parser.parseInput("x\r\n😃<a a A>", "")
        assertEquals(listOf(HtmlParseError("duplicate-attribute", 2, 9)), parser.errors)
    }

    @Test
    fun reportsErrorsInInputOrder() {
        val parser = Parser.htmlParser().apply { errorLimit = 10 }
        parser.parseInput("<!DOCTYPEhtml PUBLIC'hi'><!--", "")
        assertEquals(
            listOf(
                "missing-whitespace-before-doctype-name",
                "missing-whitespace-after-doctype-public-keyword",
                "eof-in-comment",
            ),
            parser.errors.map { it.code },
        )
    }

    @Test
    fun recordsTheRangeOfAnUnacknowledgedSelfClosingTag() {
        val parser = Parser.htmlParser().apply { errorLimit = 10 }
        parser.parseInput("<div/>", "")
        assertEquals(
            HtmlParseError("non-void-html-element-start-tag-with-trailing-solidus", 1, 1, 1, 7),
            parser.errors.single(),
        )
    }

    @Test
    fun leavesVoidAndForeignElementsAlone() {
        val parser = Parser.htmlParser().apply { errorLimit = 10 }
        parser.parseInput("<br/><svg><path/></svg><form/>", "")
        assertEquals("non-void-html-element-start-tag-with-trailing-solidus", parser.errors.single().code)
    }

    @Test
    fun rejectsInvalidProcessingInstructionTargets() {
        val parser = Parser.htmlParser().apply { errorLimit = 10 }
        parser.parseInput("<?a.b?>", "")
        assertEquals(HtmlParseError("invalid-processing-instruction-target", 1, 4), parser.errors.single())
    }

    @Test
    fun handlesMixedCaseEscapedScriptInBody() {
        val parser = Parser.htmlParser().apply { errorLimit = 10 }
        val html = "<body><script><!-- <sCrIpt></script>tail"
        parser.parseInput(html, "")
        assertEquals(HtmlParseError("eof-in-script-html-comment-like-text", 1, html.length + 1), parser.errors.single())
    }
}
