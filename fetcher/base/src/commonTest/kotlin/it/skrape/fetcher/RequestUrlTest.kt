package it.skrape.fetcher

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class RequestUrlTest {
    @Test
    fun preservesEncodedUrlPartsAndQueryOrder() {
        val request = Request(url = "https://[::1]:8080/a%2Fb?tag=one&flag&tag=two#some%20text")
        request.url { port = 9000 }

        assertEquals("https://[::1]:9000/a%2Fb?tag=one&flag&tag=two#some%20text", request.url)
    }

    @Test
    fun putsTheQueryBeforeTheFragment() {
        val request = Request(url = "https://example.test/a#results")
        request.url { queryParam { "page" to 2 } }

        assertEquals("https://example.test/a?page=2#results", request.url)
    }

    @Test
    fun refusesToRewriteAnUnknownProtocolAsHttp() {
        val original = "custom://example.test/a"
        val request = Request(url = original)
        assertFailsWith<IllegalArgumentException> { request.url { queryParam { "q" to 1 } } }
        assertEquals(original, request.url)
    }

    @Test
    fun requestDescriptionOmitsPrivateValues() {
        val request = Request(
            url = "https://example.test/?q=private-query",
            headers = mapOf("Authorization" to "private-header"),
            cookies = mapOf("session" to "private-cookie"),
            body = "private-body",
        )
        assertFalse("private-" in request.toString())
    }
}
