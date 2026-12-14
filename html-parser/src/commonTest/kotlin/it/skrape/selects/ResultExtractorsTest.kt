package it.skrape.selects

import it.skrape.core.htmlDocument
import it.skrape.selects.html5.p
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ResultExtractorsTest {

    val expectedValue = "i'm a paragraph"

    val htmlSnippet = """
        <p>$expectedValue</p>
        <p>foo</p>
    """.trimIndent()

    @Test
    fun findAllRunsTheBlockOnAnEmptyList() {
        assertTrue(htmlDocument(htmlSnippet) { findAll(".nonExistent") { isEmpty() } })
    }

    @Test
    fun canPickElementsViaSelectFunctions() {

        htmlDocument(htmlSnippet) {
            p {
                findFirst {
                    assertEquals(expectedValue, text)
                }
            }
        }
    }
}
