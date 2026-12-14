package it.skrape.fetcher

import kotlin.test.Test
import kotlin.test.assertEquals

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
}
