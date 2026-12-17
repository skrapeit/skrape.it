package it.skrape.fetcher

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SkrapeResponseSnapshotTest {
    @Test
    fun headerSkipsEmptyListsAndPreservesCaseInsensitiveValueOrder() {
        val headers = linkedMapOf(
            "X-Trace" to emptyList(),
            "x-trace" to listOf("first", "second"),
            "X-TRACE" to listOf("third"),
        )
        val response = SkrapeResponse("", SkrapeResponse.Status(200, "OK"), null, headers, cookies = emptyList())

        assertEquals("first", response.header("X-trace"))
        assertEquals(listOf("first", "second", "third"), response.headerValues("X-trace"))
        assertNull(response.header("missing"))
    }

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

        assertEquals(listOf("first", "second"), snapshot.headerValues("x-trace"))
        assertEquals(listOf(cookie, cookie.copy(value = "baz")), snapshot.cookies)
    }
}
