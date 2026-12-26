package it.skrape.core

import it.skrape.internal.parser.Parser
import it.skrape.internal.parser.nodes.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class HtmlTemplateTest {
    @Test
    fun keepsTemplateContentOutOfTheDocumentTree() {
        val doc = Parser.htmlParser().parseInput("<body><template><p>hidden</p></template><p>outside</p>", "")
        val host = doc.select("template").first()
        assertEquals(0, host.childNodeSize())
        assertEquals(1, doc.select("p").size)
        assertEquals("outside", doc.text())
        assertTrue(host.html().contains("<p>hidden</p>"))
        assertTrue(doc.outerHtml().contains("<p>hidden</p>"))
    }

    @Test
    fun closesNestedTemplatesAtEofAndCreatesTheBody() {
        val doc = htmlDocument("<template>".repeat(32) + "<tr><td>end")
        assertEquals(32, doc.findAll("template").size)
        assertEquals("end", doc.findFirst("td").text)
        assertEquals("", doc.findFirst("body").text)
    }

    @Test
    fun placesMisnestedTableContentInTheNearestTemplate() {
        val doc = htmlDocument("<table><template><tr><div>x</div></tr></template></table>")
        assertEquals("x", doc.findFirst("table > template > div").text)
    }

    @Test
    fun placesTableTextBeforeItsTableWithinTheTemplate() {
        val node = htmlDocument("<template><table>outside<tr><td>inside</td></tr></table></template>")
            .findFirst("template")
        assertEquals("outside", node.ownText)
        assertEquals("inside", node.findFirst("table").text)
    }

    @Test
    fun restoresTheSelectInTableMode() {
        val doc = htmlDocument("<table><tr><td><select><template>x</template><caption>y</table>")
        assertEquals("y", doc.findFirst("table > caption").text)
    }

    @Test
    fun keepsFormsInsideTemplatesIndependent() {
        val doc = htmlDocument("<form><template><table><form></table></template><input></form>")
        assertEquals(1, doc.findAll("template > table > form").size)
        assertEquals(1, doc.findAll("body > form > input").size)
    }

    @Test
    fun excludesInertContentsOnlyFromDomText() {
        val main = htmlDocument("<main>A<template>B</template>C</main>").findSingle("main")
        assertEquals("AC", main.textContent)
        assertEquals("", main.findSingle("template").textContent)
        assertEquals("A B C", main.text)
        assertEquals("AC", main.ownText)
        assertEquals("ABC", main.wholeText)
    }

    @Test
    fun resumesDomTextAfterNestedTemplates() {
        val doc = htmlDocument("<main>A<span><template><template><b>B</b></template></template></span>C</main>")
        assertEquals("AC", doc.findSingle("main").textContent)
        assertEquals("B", doc.findSingle("template > template > b").textContent)
    }

    @Test
    fun preservesScrapingAcrossNestedTemplates() {
        val doc = htmlDocument(
            "<template><template><a href='target'>inside</a></template></template>",
            "https://example.org/",
        )
        val link = doc.findFirst("template > template > a")
        assertEquals("inside", doc.findFirst("template").text)
        assertEquals("template", link.parent.tagName)
        assertEquals("https://example.org/target", link.absoluteUrl("href"))
    }

    @Test
    fun keepsNestedFragmentsSeparateAndSerializesTheirContentOnce() {
        val markup = "<template><template><span>deep</span></template></template><template></template>"
        val doc = Parser.htmlParser().parseInput(markup, "")
        val outer = doc.select("template").first() as TemplateElement
        val nested = outer.content.childNode(0) as TemplateElement
        val empty = doc.select("template").last() as TemplateElement
        assertSame(outer, outer.content.host)
        assertSame(outer.content, nested.parent())
        assertNull(nested.content.parent())
        assertSame(nested.content, nested.content.childNode(0).parent())
        assertEquals(0, empty.content.childNodeSize())
        assertTrue(empty.content !== nested.content)
        assertEquals(1, doc.outerHtml().split("deep").size - 1)
        assertEquals("<span>deep</span>", nested.html())
    }

    @Test
    fun parsesTemplateFragmentsWithoutReturningTheSyntheticContext() {
        val parser = Parser.htmlParser()
        val nodes = parser.parseFragmentInput("<table><form></table>", Element("template"), "")
        assertEquals("table", nodes.single().nodeName())
        assertEquals("form", nodes.single().childNode(0).nodeName())
        val after = parser.parseInput("<p>after", "")
        assertEquals("after", after.text())
    }

    @Test
    fun ignoresBaseInTemplateWhenResolvingDocumentLinks() {
        val doc = htmlDocument(
            "<template><base href='https://invalid.example/'></template><a href='page'>go</a>",
            "https://example.org/",
        )
        assertEquals("https://example.org/page", doc.findFirst("a").absoluteUrl("href"))
    }

    @Test
    fun leavesXmlTemplateElementsAlone() {
        val doc = xmlDocument("<template><item>value</item></template>")
        assertEquals("value", doc.findFirst("template > item").text)
        assertEquals("value", doc.findFirst("template").textContent)
    }
}
