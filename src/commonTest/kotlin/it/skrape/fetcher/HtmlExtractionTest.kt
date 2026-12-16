package it.skrape.fetcher

import it.skrape.core.extract
import it.skrape.core.extractor
import it.skrape.core.htmlDocument
import it.skrape.selects.ElementNotFoundException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class HtmlExtractionTest {
    @Test
    fun projectionsReuseTheResponseAndItsFinalUrl() = runTest {
        var requests = 0
        val html = """<a href="next">Next</a>"""
        val base = "https://example.org/articles/"
        val link = extractor { "a" { text to absoluteUrl("href") } }
        val client = object : Fetcher<Unit> {
            override val requestBuilder = Unit

            override suspend fun fetch(request: Unit): SkrapeResponse {
                requests++
                return SkrapeResponse(
                    body = html,
                    status = SkrapeResponse.Status(200, "OK"),
                    contentType = "text/html",
                    headers = emptyMap(),
                    baseUri = base,
                    cookies = emptyList(),
                )
            }
        }

        skrape(client) {
            assertEquals("Next" to "${base}next", extract(link))
            assertEquals(htmlDocument(html, base).extract(link), extract(link))
            assertFailsWith<ElementNotFoundException> { extract { "h1" { text } } }
            assertEquals("Next", extract { "a" { text } })
            assertEquals(200, response { status.code })
            assertNull(extract { ".missing" { textOrNull } })
            assertEquals("OK" to "Next", response { status.message to htmlDocument { "a" { text } } })
        }
        assertEquals(1, requests)
    }
}
