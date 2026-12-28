package it.skrape.consumer

import it.skrape.core.extract
import it.skrape.core.htmlDocument
import it.skrape.core.pageMetadata
import it.skrape.fetcher.HttpFetcher
import it.skrape.fetcher.Fetcher
import it.skrape.fetcher.Request
import it.skrape.fetcher.SkrapeResponse
import it.skrape.fetcher.extract
import it.skrape.fetcher.skrape
import it.skrape.matchers.toBeNotPresent
import it.skrape.matchers.toBePresent
import it.skrape.matchers.toHaveInnerHtml
import it.skrape.matchers.toMatchHtml
import it.skrape.selects.ElementNotFoundException
import it.skrape.selects.Image
import it.skrape.selects.Link
import it.skrape.selects.links
import kotlinx.coroutines.test.runTest
import kotlinx.html.div
import kotlinx.html.id
import kotlinx.html.span
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class PublishedLibraryTest {
    @Test
    fun preparesHtmlTextForAnXmlConsumer() {
        assertEquals("a b" to "x\uFFFD", readXmlCharacters("<p title='a&#12;b'>x\uFFFF</p>"))
    }

    @Test
    fun usesTheSameMappingWithLocalHtmlAndBothHttpEntryPoints() = runTest {
        val host = "http://127.0.0.1:18765"
        val local = htmlDocument("<h1>News</h1>").extract(readArticle)
        assertEquals(Article("News", null), local)
        assertEquals(local, skrape("$host/anonymous", readArticle))
        assertEquals(Article("News", "Alex"), skrape {
            request { url = "$host/article" }
            extract(readArticle)
        })
        assertEquals("$host/redirected/article", skrape("$host/redirect") {
            "a" { absoluteUrl("href") }
        })
    }

    @Test
    fun extractsOptionalContentAndDistinctPairs() {
        val doc = htmlDocument(
            """
            <article>
              <h1>News</h1>
              <a href="/1">Read</a><a href="/2">Read</a><a href="/1">Read</a>
              <img alt="Logo" src="a.png"><img alt="Logo" src="b.png"><img alt="Logo" src="a.png">
            </article>
            """.trimIndent(),
        )
        val article = doc.findSingle("article")
        assertEquals("News", article.findFirst("h1").text)
        assertEquals("Unknown", article.findFirstOrNull(".author") { text } ?: "Unknown")
        article.findAll(".error").toBeNotPresent
        assertEquals(listOf("/1", "/2", "/1"), doc.findAll("a").links.map { it.url })
        assertEquals(listOf(Link("Read", "/1"), Link("Read", "/2")), article.links.distinct())
        (val url, val text) = article.links.first()
        assertEquals("/1", url)
        assertEquals("Read", text)
        assertEquals(listOf("a.png", "b.png", "a.png"), article.images.map { it.url })
        assertEquals(listOf(Image("Logo", "a.png"), Image("Logo", "b.png")), article.images.distinct())
    }

    @Test
    fun distinguishesMissingElementsFromMissingAndEmptyAttributes() {
        val page = htmlDocument("""<img src="logo.png"><img src="banner.png" alt="">""")
        assertNull(page.findFirstOrNull(".missing"))
        assertFailsWith<ElementNotFoundException> { page.findFirst(".missing") }
        val logo = page.findFirstOrNull("img").toBePresent
        assertNull(logo.attribute("alt"))
        assertEquals("", page.findFirst("img[alt]").attribute("alt"))
        assertEquals(listOf(Image(null, "logo.png"), Image("", "banner.png")), page.images.distinct())
    }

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
    fun returnsAnImmutableArticleWithOneFetchPerExtraction() = runTest {
        var calls = 0
        val counting = object : Fetcher<Request> by HttpFetcher {
            override suspend fun fetch(request: Request): SkrapeResponse {
                calls++
                return HttpFetcher.fetch(request)
            }
        }
        val host = "http://127.0.0.1:18765"
        assertEquals(Article("News", "Alex"), fetchArticle("$host/article", counting))
        assertEquals(1, calls)
        assertEquals(Article("News", null), fetchArticle("$host/anonymous", counting))
        assertEquals(2, calls)
        assertFailsWith<ElementNotFoundException> { fetchArticle("$host/page", counting) }
        assertEquals(3, calls)
    }

    @Test
    fun usesTheFinalUrlForRelativeLinksAfterRedirects() = runTest {
        val result = HttpFetcher.fetch(Request(url = "http://127.0.0.1:18765/redirect"))

        val metadata = result.htmlDocument(pageMetadata)
        assertEquals("Published library", metadata.title)
        assertEquals("http://127.0.0.1:18765/redirected/article", metadata.canonicalUrl)
        assertEquals(200, result.status.code)
        assertEquals("http://127.0.0.1:18765/redirected/page", result.baseUri)
        assertEquals("http://127.0.0.1:18765/redirected/article", result.htmlDocument {
            "a" { findFirst { absoluteUrl("href") } }
        })
    }
}
