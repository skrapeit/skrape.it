package it.skrape.fetcher

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SkrapeResponseSnapshotTest {
    @Test
    fun keepsBinaryPayloadIndependentOfInputAndOutputBuffers() {
        val bytes = byteArrayOf(0, -1, 42)
        val status = SkrapeResponse.Status(200, "OK")
        val response = SkrapeResponse.binary(bytes, status, "application/wasm", emptyMap(), cookies = emptyList())
        bytes.fill(0)
        checkNotNull(response.binaryBody).fill(1)
        assertContentEquals(byteArrayOf(0, -1, 42), response.binaryBody)
        assertEquals(byteArrayOf(0, -1, 42).decodeToString(), response.body)
        assertNull(SkrapeResponse("", status, null, emptyMap(), cookies = emptyList()).binaryBody)
    }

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
