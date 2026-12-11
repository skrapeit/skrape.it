package it.skrape.selects

import it.skrape.core.htmlDocument
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DocTest {

    private fun aValidDocument(suffix: String = "") =
        htmlDocument("<p>Hello <b> there </b> now! </p> $suffix")

    @Test
    fun canGetText() {
        assertEquals("Hello there now!", aValidDocument().text)
    }

    @Test
    fun canGetWholeText() {
        assertEquals("Hello  there  now!  ", aValidDocument().wholeText)
    }

    @Test
    fun canGetHtml() {
        assertEquals(
            """<html>
              | <head></head>
              | <body>
              |  <p>Hello <b> there </b> now!</p>
              | </body>
              |</html>
            """.trimMargin(),
            aValidDocument().html,
        )
    }

    @Test
    fun canGetOuterHtml() {
        assertEquals(
            """<html>
              | <head></head>
              | <body>
              |  <p>Hello <b> there </b> now!</p>
              | </body>
              |</html>
            """.trimMargin(),
            aValidDocument().outerHtml,
        )
    }

    @Test
    fun canGetTitleText() {
        val doc = htmlDocument("<head><title>hallo</title></head><body><p>hello</p></body>")
        assertEquals("hallo", doc.titleText)
    }

    @Test
    fun bodyTitleDoesNotSupplyTheDocumentTitle() {
        assertTrue(aValidDocument("<title>body title</title>").titleText.isEmpty())
    }

    @Test
    fun canGetAllElementsOfTheDocument() {
        val tags = aValidDocument("<title>hallo</title>").findAll {
            map { it.tagName }
        }
        assertEquals(listOf("#root", "html", "head", "body", "p", "b", "title"), tags)
    }

    @Test
    fun throwExceptionIfElementsCouldNotBeFoundByDefault() {
        val doc = aValidDocument()
        assertFailsWith<ElementNotFoundException> {
            doc findAll ".non-existent"
        }
    }

    @Test
    fun throwExceptionIfElementCouldNotBeFoundByDefault() {
        val doc = aValidDocument()
        assertFailsWith<ElementNotFoundException> {
            doc findFirst ".non-existent"
        }
    }

    @Test
    fun willReturnEmptyListInRelaxedModeIfElementCouldNotBeFound() {
        val doc = aValidDocument().apply { relaxed = true }
        assertTrue((doc findAll ".non-existent").isEmpty())
    }

    @Test
    fun willReturnEmptyElementInRelaxedModeIfElementCouldNotBeFound() {
        val doc = aValidDocument().apply { relaxed = true }
        val missing = doc.findFirst(".non-existent")
        assertFalse(missing.isPresent)
        assertTrue(missing.allElements.isEmpty())
        assertTrue(missing.text.isEmpty())
    }

    @Test
    fun willThrowExceptionWhenNonRelaxedAndFindingOverDefaultedElement() {
        val doc = aValidDocument()
        assertFailsWith<ElementNotFoundException> { doc.findFirst(".non-existent").findFirst(".non-existing") }
    }

    @Test
    fun willReturnADefaultElementWhenRelaxedAndFindingOverADefaultedElement() {
        val doc = aValidDocument().apply { relaxed = true }
        val nested = doc.selection(".non-existent") {
            findFirst { findFirst(".also-missing") }
        }
        assertFalse(nested.isPresent)
    }

    @Test
    fun canGetAllChildrenOfDocumentViaLambda() {
        val children = aValidDocument().children { this }
        assertEquals(listOf("html"), children.map { it.tagName })
        assertEquals(listOf("head", "body"), children.first().children { map { it.tagName } })
    }
}
