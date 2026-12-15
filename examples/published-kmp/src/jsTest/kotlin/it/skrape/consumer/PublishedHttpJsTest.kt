package it.skrape.consumer

import it.skrape.fetcher.HttpFetcher
import it.skrape.fetcher.Request
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class PublishedHttpJsTest {
    private val isBrowser: Boolean = js("typeof window !== 'undefined'")

    @Test
    fun rejectsAnUnsupportedProxyBeforeFetching() = runTest {
        val request = Request(url = "http://127.0.0.1:18765/page").apply { proxy = "http://localhost:8080" }
        assertFailsWith<UnsupportedOperationException> { HttpFetcher.fetch(request) }
    }

    @Test
    fun exposesTheRedirectResponseAllowedByFetchWhenFollowingIsDisabled() = runTest {
        val result = HttpFetcher.fetch(Request(
            url = "http://127.0.0.1:18765/redirect",
            followRedirects = false,
        ))

        assertEquals("", result.responseBody)
        assertEquals("http://127.0.0.1:18765/redirect", result.baseUri)
        if (isBrowser) {
            assertEquals(0, result.responseStatus.code)
            assertTrue(result.headers.isEmpty())
        } else {
            assertEquals(302, result.responseStatus.code)
            assertEquals(listOf("/redirected/hop"), result.httpHeaderValues("location"))
        }
    }

    @Test
    fun preservesHeadersExposedByFetchAndKeepsConcurrentUrlsSeparate() = runTest {
        val redirected = async { HttpFetcher.fetch(Request(url = "http://127.0.0.1:18765/redirect")) }
        val direct = HttpFetcher.fetch(Request(url = "http://127.0.0.1:18765/page"))

        assertEquals("http://127.0.0.1:18765/page", direct.baseUri)
        assertEquals("http://127.0.0.1:18765/redirected/page", redirected.await().baseUri)
        assertEquals(listOf("first, second"), direct.httpHeaderValues("x-trace"))
        if (isBrowser) {
            assertTrue(direct.httpHeaderValues("Set-Cookie").isEmpty())
            assertTrue(direct.cookies.isEmpty())
        } else {
            assertEquals(
                listOf("first=one; HttpOnly", "second=two; Expires=Wed, 21 Oct 2037 07:28:00 GMT"),
                direct.httpHeaderValues("Set-Cookie"),
            )
            assertEquals(listOf("first", "second"), direct.cookies.map { it.name })
        }
    }
}
