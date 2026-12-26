package it.skrape.consumer

import it.skrape.core.htmlDocument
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
    fun fetchesHtmlFromTheTestServerAndResolvesRelativeLinks() = runTest {
        val url = if (isBrowser) {
            val origin: String = js("window.location.origin")
            "$origin/base/kotlin/same-origin.html"
        } else {
            "http://127.0.0.1:18765/page"
        }
        val result = HttpFetcher.fetch(Request(url = url))
        assertEquals(200, result.status.code)
        assertEquals(url, result.baseUri)
        result.htmlDocument {
            assertEquals("Published library", titleText)
            assertEquals(url.substringBeforeLast('/') + "/article", findSingle("a").absoluteUrl("href"))
        }
    }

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

        assertEquals("", result.body)
        assertEquals("http://127.0.0.1:18765/redirect", result.baseUri)
        if (isBrowser) {
            assertEquals(0, result.status.code)
            assertTrue(result.headers.isEmpty())
        } else {
            assertEquals(302, result.status.code)
            assertEquals(listOf("/redirected/hop"), result.headerValues("location"))
        }
    }

    @Test
    fun preservesHeadersExposedByFetchAndKeepsConcurrentUrlsSeparate() = runTest {
        val redirected = async { HttpFetcher.fetch(Request(url = "http://127.0.0.1:18765/redirect")) }
        val direct = HttpFetcher.fetch(Request(url = "http://127.0.0.1:18765/page"))

        assertEquals("http://127.0.0.1:18765/page", direct.baseUri)
        assertEquals("http://127.0.0.1:18765/redirected/page", redirected.await().baseUri)
        assertEquals(listOf("first, second"), direct.headerValues("x-trace"))
        if (isBrowser) {
            assertTrue(direct.headerValues("Set-Cookie").isEmpty())
            assertTrue(direct.cookies.isEmpty())
        } else {
            assertEquals(
                listOf("first=one; HttpOnly", "second=two; Expires=Wed, 21 Oct 2037 07:28:00 GMT"),
                direct.headerValues("Set-Cookie"),
            )
            assertEquals(listOf("first", "second"), direct.cookies.map { it.name })
        }
    }
}
