package it.skrape.consumer

import it.skrape.core.extract
import it.skrape.core.htmlDocument
import it.skrape.markdown.toMarkdown
import kotlin.test.Test
import kotlin.test.assertEquals

class PublishedMarkdownTest {
    @Test
    fun readsFieldsAndMarkdownFromTheSameArticle() {
        val page = htmlDocument(
            "<nav>Archive</nav><article><h1>Title</h1><p>Read <a href='/next'>next</a>.</p></article>",
            baseUri = "https://example.test/",
        )
        val article = page.findSingle("article")

        assertEquals(Article("Title", null), article.extract(readArticle))
        assertEquals("# Title\n\nRead [next](https://example.test/next).", article.toMarkdown())
    }
}
