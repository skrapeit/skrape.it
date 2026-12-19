package it.skrape.consumer

import it.skrape.*
import it.skrape.fetcher.*
import it.skrape.matchers.ContentType
import it.skrape.matchers.toBe
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class PublishedImportsTest {
    @Test
    fun textConstructorStillHasAnUnambiguousReference() {
        val create = ::SkrapeResponse
        val response = create("ok", SkrapeResponse.Status(200, "OK"), null, emptyMap(), "", emptyList())
        assertEquals("ok", response.body)
    }

    @Test
    fun binaryPayloadKeepsNonTextBytes() {
        val bytes = byteArrayOf(0, -1, -128)
        val response = SkrapeResponse.binary(
            binaryBody = bytes,
            status = SkrapeResponse.Status(200, "OK"),
            contentType = "application/octet-stream",
            headers = emptyMap(),
            cookies = emptyList(),
        )
        assertContentEquals(bytes, response.binaryBody)
    }

    @Test
    fun acceptsBothWildcardImports() = runTest {
        assertEquals(1, skrape { 1 })
        assertEquals(2, skrape(HttpFetcher) { 2 })
    }

    @Test
    fun customFetchersAndKotlinResultsCanShareImports() = runTest {
        val custom = object : Fetcher<Unit> {
            override val requestBuilder = Unit

            override suspend fun fetch(request: Unit) = SkrapeResponse(
                body = "OK",
                status = SkrapeResponse.Status(200, "OK"),
                contentType = "text/plain",
                headers = emptyMap(),
                cookies = emptyList(),
            )
        }
        val outcome: Result<SkrapeResponse> = runCatching { skrape(custom) { response { this } } }
        val page = outcome.getOrThrow()
        page.contentType toBe ContentType.TEXT_PLAIN
        assertEquals("OK", page.body)
    }
}
