package it.skrape.selects

import it.skrape.core.htmlDocument
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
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
    fun missingCollectionsAreEmptyAndRequiredElementsThrow() {
        val doc = aValidDocument()
        assertTrue((doc findAll ".non-existent").isEmpty())
        assertFailsWith<ElementNotFoundException> { doc findFirst ".non-existent" }
    }

    @Test
    fun nestedOptionalLookupsNeedNoModeOrExceptionHandler() {
        val doc = aValidDocument()
        assertNull(doc.findFirstOrNull("p") { findFirstOrNull(".missing") { text } })
        assertNull(doc.findFirstOrNull(".missing") { error("must not run") })
        assertEquals("fallback", doc.findFirstOrNull("aside")?.text ?: "fallback")
        assertFailsWith<ElementNotFoundException> { doc.findFirstOrNull("p") { findFirst("aside") } }
    }

    @Test
    fun canGetAllChildrenOfDocumentViaLambda() {
        val children = aValidDocument().children { this }
        assertEquals(listOf("html"), children.map { it.tagName })
        assertEquals(listOf("head", "body"), children.first().children { map { it.tagName } })
    }
}
