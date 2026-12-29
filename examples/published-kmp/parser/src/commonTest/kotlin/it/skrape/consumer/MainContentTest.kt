package it.skrape.consumer

import it.skrape.core.MainContentReason
import it.skrape.core.htmlDocument
import it.skrape.core.mainContent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class MainContentTest {
    private val notice = "The library opens an hour earlier during the exam period. " +
        "Readers can reserve a desk online or at the front desk."

    @Test
    fun readsTheNoticeWithoutMarkdownOrBrowserDependencies() {
        val menu = "<nav><a href='/'>Home</a></nav>"
        val article = htmlDocument("$menu<article><p>$notice</p></article>").mainContent()
        assertEquals(MainContentReason.SEMANTIC_LANDMARK, article.reason)
        assertEquals(notice, assertNotNull(article.element).text)

        val plain = htmlDocument("$menu<div><p>$notice</p></div>").mainContent()
        assertEquals(MainContentReason.TEXT_DENSITY, plain.reason)
        assertEquals(notice, assertNotNull(plain.element).text)
    }

    @Test
    fun declinesToExtractAHeadlineWithoutAnArticleBody() {
        val result = htmlDocument("<article><h1>Library hours</h1></article>").mainContent()
        assertEquals(MainContentReason.INSUFFICIENT_TEXT, result.reason)
        assertNull(result.element)
    }
}
