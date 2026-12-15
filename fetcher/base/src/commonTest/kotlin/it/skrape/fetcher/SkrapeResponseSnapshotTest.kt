package it.skrape.fetcher

import kotlin.test.Test
import kotlin.test.assertEquals

class SkrapeResponseSnapshotTest {
    @Test
    fun keepsHeadersAndCookiesWhenTheFetcherReusesItsBuffers() {
        val values = mutableListOf("first", "second")
        val headers = mutableMapOf("X-Trace" to values)
        val cookie = requireNotNull("foo=bar".toCookie("skrape.it"))
        val cookies = mutableListOf(cookie, cookie.copy(value = "baz"))
        val snapshot = SkrapeResponse("", SkrapeResponse.Status(200, "OK"), null, headers, cookies = cookies)
        values.clear()
        headers.clear()
        cookies.clear()

        assertEquals(listOf("first", "second"), snapshot.httpHeaderValues("x-trace"))
        assertEquals(listOf(cookie, cookie.copy(value = "baz")), snapshot.cookies)
    }
}
