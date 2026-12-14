package it.skrape.fetcher

import kotlin.test.Test
import kotlin.test.assertEquals

class RequestHeadersTest {
    @Test
    fun mergesBlocksWithExistingHeadersWithoutChangingTheInputMap() {
        val original = mutableMapOf("Accept" to "text/plain", "X-Version" to "1")
        val request = Request(headers = original).apply {
            headers {
                "accept" to "text/html"
                "X-Trace" to "first"
                "x-trace" to "second"
            }
            headers { "Accept-Language" to "de" }
        }

        assertEquals(mapOf("Accept" to "text/plain", "X-Version" to "1"), original)
        assertEquals(
            mapOf("accept" to "text/html", "X-Version" to "1", "x-trace" to "second", "Accept-Language" to "de"),
            request.headers,
        )
    }

    @Test
    fun bodyAndHeadersRespectDeclarationOrder() {
        val request = Request()
        request.headers { "content-type" to "text/plain" }
        request.body { json("{}") }
        assertEquals(mapOf("Content-Type" to "application/json"), request.headers)

        request.headers { "CONTENT-TYPE" to "application/problem+json" }
        assertEquals(mapOf("CONTENT-TYPE" to "application/problem+json"), request.headers)
        request.headers = mapOf("Accept" to "text/html")
        assertEquals(mapOf("Accept" to "text/html"), request.headers)
    }
}
