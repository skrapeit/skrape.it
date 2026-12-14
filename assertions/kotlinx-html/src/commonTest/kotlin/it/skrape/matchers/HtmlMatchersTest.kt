package it.skrape.matchers

import it.skrape.core.htmlDocument
import kotlinx.html.b
import kotlinx.html.div
import kotlinx.html.id
import kotlinx.html.span
import kotlinx.html.td
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

class HtmlMatchersTest {
    @Test
    fun comparesAttributesAndClassTokensAtEveryLevel() {
        val source = "<div class='bar\tfoo bar' id='xx'><span class='b a' id='y'>A &amp; B</span></div>"
        val actual = htmlDocument(source).findFirst("div")
        val matched = actual toMatchHtml {
            div("foo bar") {
                id = "xx"
                span("a b") {
                    id = "y"
                    +"A & B"
                }
            }
        }
        assertSame(actual, matched)
    }

    @Test
    fun comparesMultipleChildrenInTheirTableContext() {
        val row = htmlDocument("<table><tr><td>one</td><td>two</td></tr></table>").findFirst("tr")
        row toHaveInnerHtml {
            td { +"one" }
            td { +"two" }
        }
        row.findFirst("td") toMatchHtml { td { +"one" } }
        assertFailsWith<AssertionError> { row toHaveInnerHtml { td { +"one" } } }
    }

    @Test
    fun detectsAttributeAndClassDifferences() {
        val actual = htmlDocument("<div class='a'></div>").findFirst("div")
        assertFailsWith<AssertionError> { actual toMatchHtml { div("A") {} } }
        assertFailsWith<AssertionError> { actual toMatchHtml { div {} } }
        assertFailsWith<AssertionError> { actual toMatchHtml { div("a") { id = "extra" } } }
    }

    @Test
    fun comparesTagsAndTextInOrderAndReportsBothSides() {
        val actual = htmlDocument("<div><span>1</span></div>").findFirst("div")
        assertFailsWith<AssertionError> { actual toHaveInnerHtml { b { +"1" } } }
        assertFailsWith<AssertionError> { actual toHaveInnerHtml { span { +" 1 " } } }
        val error = assertFailsWith<AssertionError> {
            actual toHaveInnerHtml { span { +"changed" } }
        }
        assertContains(error.message.orEmpty(), "<span>changed</span>")
        assertContains(error.message.orEmpty(), "<span>1</span>")

        val siblings = htmlDocument("<div><span>1</span><b>2</b></div>").findFirst("div")
        assertFailsWith<AssertionError> {
            siblings toHaveInnerHtml {
                b { +"2" }
                span { +"1" }
            }
        }
    }

    @Test
    fun distinguishesEmptyContentFromAMissingSelection() {
        val doc = htmlDocument("<div></div>").apply { relaxed = true }
        doc.findFirst("div") toHaveInnerHtml {}
        assertFailsWith<AssertionError> { doc.findFirst("p") toHaveInnerHtml {} }
    }
}
