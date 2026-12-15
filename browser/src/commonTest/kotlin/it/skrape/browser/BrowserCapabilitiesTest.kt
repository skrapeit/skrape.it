package it.skrape.browser

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.time.Duration
import kotlin.time.Duration.Companion.microseconds
import kotlin.time.Duration.Companion.seconds

class BrowserCapabilitiesTest {
    private val url = "https://example.test/"

    @Test
    fun validatesTheDurationBeforeStartingTheBrowser() {
        assertEquals(5.seconds, BrowserRequest(url).timeout)
        for (invalid in listOf(Duration.ZERO, 500.microseconds, Duration.INFINITE)) {
            assertFailsWith<IllegalArgumentException> { BrowserRequest(url, timeout = invalid).validate() }
        }
    }

    @Test
    fun neverWrapsAnExceptionFromTheResponseBlock() = runTest {
        val original = IllegalStateException("caller")
        val thrown = assertFailsWith<IllegalStateException> {
            skrape(RenderOnly()) {
                request { url = "https://example.test/" }
                response<Unit> { throw original }
            }
        }
        assertSame(original, thrown)
    }

    @Test
    fun rejectsTheWholeSequenceBeforeAnEarlierClick() = runTest {
        val backend = RenderOnly()
        val failure = assertFailsWith<UnsupportedBrowserAction> {
            skrape(backend) {
                request {
                    url = "https://example.test/"
                    actions {
                        click("button")
                        fill("input", "private value")
                    }
                }
                response { html }
            }
        }
        assertEquals(1, failure.stepIndex)
        assertEquals("Fixture", failure.backend)
        assertEquals(BrowserAction.FILL, failure.action)
        assertFalse(failure.message.orEmpty().contains("private value"))
        assertEquals(0, backend.calls)
    }

    @Test
    fun aKnownHtmlOnlyBackendIsNeverStartedByTheFetcher() = runTest {
        val backend = RenderOnly()
        val request = BrowserRequest(url)
        assertFailsWith<NavigationUnavailable> { backend.asFetcher().fetch(request) }
        assertEquals(0, backend.calls)
        assertNull(backend.render(request).navigation)
        assertEquals(1, backend.calls)
    }

    @Test
    fun unknownBackendsMayOmitNavigationButCannotInventStatusOrReuseStaleData() = runTest {
        var calls = 0
        val backend = BrowserBackend {
            calls++
            val navigation = when (calls) {
                1 -> null
                2 -> Navigation(200, responseUrl = url)
                else -> Navigation(200)
            }
            BrowserSnapshot("changed", "${url}new", navigation)
        }
        assertNull(backend.capabilities().actions)
        assertEquals(BrowserSupport.UNKNOWN, backend.capabilities().navigation.status)
        repeat(3) { assertFailsWith<NavigationUnavailable> { backend.asFetcher().fetch(BrowserRequest(url)) } }
        assertEquals(3, calls)
    }

    @Test
    fun usesTheRedirectTargetAndPreservesRepeatedHeadersAndCookies() = runTest {
        val target = "${url}final"
        val headers = listOf("X-Trace" to "a", "x-trace" to "b", "Set-Cookie" to "x=1", "Set-Cookie" to "y=2")
        val backend = BrowserBackend {
            BrowserSnapshot("done", "$target#details", Navigation(201, headers = headers, responseUrl = target))
        }
        val result = backend.asFetcher().fetch(BrowserRequest(url))
        assertEquals(201, result.responseStatus.code)
        assertEquals("$target#details", result.baseUri)
        assertEquals(listOf("a", "b"), result.httpHeaderValues("x-trace"))
        assertEquals(listOf("x", "y"), result.cookies.map { it.name })
    }

    private class RenderOnly : BrowserBackend {
        var calls = 0

        override fun capabilities(steps: List<BrowserStep>) = BrowserCapabilities(
            "Fixture",
            actions = setOf(BrowserAction.CLICK),
            navigation = NavigationCapabilities(BrowserSupport.UNSUPPORTED),
        )

        override suspend fun render(request: BrowserRequest): BrowserSnapshot {
            calls++
            return BrowserSnapshot("done", request.url)
        }
    }
}
