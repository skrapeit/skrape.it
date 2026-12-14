package it.skrape.consumer

import it.skrape.core.htmlDocument
import it.skrape.fetcher.AsyncFetcher
import it.skrape.fetcher.Request
import it.skrape.matchers.toHaveInnerHtml
import it.skrape.matchers.toMatchHtml
import kotlinx.coroutines.test.runTest
import kotlinx.html.div
import kotlinx.html.id
import kotlinx.html.span
import kotlin.test.Test
import kotlin.test.assertEquals

class PublishedLibraryTest {
    @Test
    fun matchesMarkupFromKotlinxHtml() {
        val card = htmlDocument("""<div class="bar foo" id="xx"><span>Hello</span></div>""").findFirst("div")
        card toMatchHtml {
            div("foo bar") {
                id = "xx"
                span { +"Hello" }
            }
        }
        card toHaveInnerHtml { span { +"Hello" } }
    }

    @Test
    fun parsesHtml() {
        assertEquals("Published library", parseTitle("<title>Published library</title>"))
    }

    @Test
    fun fetchesHtml() = runTest {
        assertEquals("Published library", fetchTitle("http://127.0.0.1:18765/page"))
    }

    @Test
    fun usesTheFinalUrlForRelativeLinksAfterRedirects() = runTest {
        val result = AsyncFetcher.fetch(Request(url = "http://127.0.0.1:18765/redirect"))

        assertEquals(200, result.responseStatus.code)
        assertEquals("http://127.0.0.1:18765/redirected/page", result.baseUri)
        assertEquals("http://127.0.0.1:18765/redirected/article", result.htmlDocument {
            "a" { findFirst { absoluteUrl("href") } }
        })
    }
}
