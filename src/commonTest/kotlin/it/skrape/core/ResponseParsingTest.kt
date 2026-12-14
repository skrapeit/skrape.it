package it.skrape.core

import it.skrape.fetcher.SkrapeResponse
import kotlin.test.Test
import kotlin.test.assertEquals

class ResponseParsingTest {
    @Test
    fun usesTheResponseBaseUriWhenParsingAResult() {
        val response = SkrapeResponse(
            responseBody = """<a href="next.html">Next</a>""",
            responseStatus = SkrapeResponse.Status(200, "OK"),
            contentType = "text/html",
            headers = emptyMap(),
            baseUri = "https://example.test/results/current.html",
            cookies = emptyList(),
        )

        assertEquals("https://example.test/results/next.html", response.document.findFirst("a").absoluteUrl("href"))
        assertEquals("Next", response.htmlDocument { findFirst("a").text })
    }
}
