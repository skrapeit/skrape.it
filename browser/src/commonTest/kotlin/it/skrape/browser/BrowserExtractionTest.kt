package it.skrape.browser

import it.skrape.core.extractor
import it.skrape.selects.ElementNotFoundException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame

class BrowserExtractionTest {
    private val url = "https://example.test/"

    @Test
    fun projectionsShareActionsAndUseTheFinalUrlWithoutNavigationMetadata() = runTest {
        val renders = mutableListOf<BrowserRequest>()
        val browser = BrowserBackend { request ->
            renders.add(request)
            BrowserSnapshot("""<a href="next">${renders.size}</a>""", "${url}after/")
        }
        val link = extractor { "a" { text to absoluteUrl("href") } }
        skrape(browser) {
            request {
                url = this@BrowserExtractionTest.url
                actions { click("#submit") }
            }
            assertNull(response { navigation })
            assertEquals("1" to "${url}after/next", extract(link))
            assertFailsWith<ElementNotFoundException> { extract { "h1" { text } } }
            assertNull(extract { "h1" { textOrNull } })
            assertEquals("1", extract { "a" { text } })
            assertEquals(listOf(BrowserStep.Click("#submit")), renders.single().steps)
            assertFailsWith<IllegalStateException> { request { actions { click("#again") } } }
            val refreshed = render()
            assertSame(refreshed, response { this })
            assertEquals("2", extract(link).first)
            assertEquals(2, renders.size)
            assertEquals(renders.first(), renders.last())
        }
    }

    @Test
    fun concurrentReadersShareTheRender() = runTest {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var calls = 0
        val scraper = BrowserScraper(BrowserBackend {
            calls++
            started.complete(Unit)
            release.await()
            BrowserSnapshot("<h1>Done</h1>", url)
        })
        val title = async { scraper.extract { "h1" { text } } }
        started.await()
        val snapshot = async { scraper.response { html } }
        assertFailsWith<IllegalStateException> { scraper.request { url = "changed" } }
        release.complete(Unit)
        assertEquals("Done", title.await())
        assertEquals("<h1>Done</h1>", snapshot.await())
        assertEquals(1, calls)
    }

    @Test
    fun aFailedRenderRequiresAnExplicitRetry() = runTest {
        var calls = 0
        val failure = BrowserFailure("lost connection after submit")
        val browser = BrowserBackend {
            if (++calls == 1) throw failure
            BrowserSnapshot("<title>Done</title>", url)
        }
        skrape(browser) {
            assertSame(failure, assertFailsWith<BrowserFailure> { extract { titleText } })
            assertSame(failure, assertFailsWith<BrowserFailure> { response { html } })
            assertEquals(1, calls)
            render()
            assertEquals("Done", extract { titleText })
            assertEquals(2, calls)
        }
    }

    @Test
    fun cancellationDoesNotReplayActions() = runTest {
        val started = CompletableDeferred<Unit>()
        var calls = 0
        val scraper = BrowserScraper(BrowserBackend {
            calls++
            started.complete(Unit)
            awaitCancellation()
        })
        val job = launch { scraper.response { html } }
        started.await()
        job.cancelAndJoin()
        assertFailsWith<CancellationException> { scraper.extract { text } }
        assertEquals(1, calls)
    }
}
