package it.skrape.consumer

import it.skrape.core.MainContentReason
import it.skrape.core.htmlDocument
import it.skrape.core.mainContent
import it.skrape.markdown.toMarkdown
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PublishedMainContentTest {
    @Test
    fun inspectsTiedReportsBeforeFormattingOnlyTheRequestedRegion() {
        val report = "The ferry now leaves every hour from the old harbour. " +
            "Passengers can buy tickets at the pier before boarding."
        val page = htmlDocument(
            """
            <article id="west"><h1>West</h1><p>$report</p></article>
            <article id="east"><h1>East</h1><p>$report</p></article>
            """.trimIndent(),
        )
        val result = page.mainContent()
        assertEquals(MainContentReason.AMBIGUOUS, result.reason)
        assertNull(result.element)
        assertEquals(listOf("west", "east"), result.candidates.map { it.id })

        val chosen = page.mainContent(selector = "#east")
        assertEquals(MainContentReason.EXPLICIT_SELECTOR, chosen.reason)
        val article = assertNotNull(chosen.element)
        assertEquals("East", article.findSingle("h1").text)
        assertEquals("# East\n\n$report", article.toMarkdown())
    }
}
