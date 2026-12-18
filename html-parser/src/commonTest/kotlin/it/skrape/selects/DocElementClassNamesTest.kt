package it.skrape.selects

import it.skrape.core.htmlDocument
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DocElementClassNamesTest {
    @Test
    fun splitsClassNamesOnAllHtmlWhitespace() {
        val markup = """<div class=" foo&#9;bar&#10;baz&#12;qux  quux&#13;corge foo ">x</div>"""
        val element = htmlDocument(markup).findFirst("div")

        assertEquals(setOf("foo", "bar", "baz", "qux", "quux", "corge"), element.classNames)
        assertTrue(element.hasClass("bar"))
        assertTrue(element.hasClass("baz"))
        assertTrue(element.hasClass("quux"))
        assertTrue(element.hasClass("corge"))
    }

    @Test
    fun generatedPathsAndDslFiltersUseOnlyHtmlClassSeparators() {
        val doc = htmlDocument("<div class='foo&nbsp;bar'>Match</div><div class='foo bar'>Other</div>")
        val path = doc.findFirst("div").toCssSelector
        assertEquals("Match", doc.findSingle(path).text)
        assertEquals("Other", doc.findSingle(".foo").text)
        assertEquals("Match", doc.selection("div") {
            withClass("foo\u00A0bar")
            findSingle().text
        })
    }

    @Test
    fun keepsNonSeparatorsInClassNames() {
        val markup = "<div class=\"&nbsp;leading non&nbsp;breaking foo\u000Bbar &nbsp; trailing&nbsp;\">x</div>"
        val element = htmlDocument(markup).findFirst("div")

        val expected = setOf("\u00A0leading", "non\u00A0breaking", "foo\u000Bbar", "\u00A0", "trailing\u00A0")
        assertEquals(expected, element.classNames)
        assertTrue(element.hasClass("foo\u000Bbar"))
        assertFalse(element.hasClass("foo"))
    }
}
