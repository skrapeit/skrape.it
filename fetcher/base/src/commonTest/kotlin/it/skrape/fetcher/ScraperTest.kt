package it.skrape.fetcher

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
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ScraperTest {
    @Test
    fun cannotSendAnUnfinishedRequest() = runTest {
        val scraper = Scraper(fetcher { reply("ready") })
        scraper.request {
            assertFailsWith<IllegalStateException> { scraper.response { responseBody } }
        }
        assertEquals("ready", scraper.response { responseBody })
    }

    @Test
    fun projectionsShareOneRequestUntilAnExplicitScrape() = runTest {
        var calls = 0
        val client = fetcher {
            calls++
            reply(calls.toString())
        }
        skrape(client) {
            request { method = Method.POST }
            assertEquals(200, response { responseStatus.code })
            assertEquals("1", response { responseBody })
            assertEquals("1", extractIt({ StringBuilder() }) { it.append(responseBody) }.toString())
            assertEquals(1, calls)

            assertFailsWith<IllegalStateException> { request { method = Method.GET } }
            assertEquals(Method.POST, preparedRequest.method)
            assertEquals("2", scrape().responseBody)
            assertEquals("2", response { responseBody })
        }
        assertEquals("3", skrape(client) { response { responseBody } })
        assertEquals(3, calls)
    }

    @Test
    fun directEditsOnlyAffectAnExplicitFetch() = runTest {
        skrape(fetcher { reply(it.url) }) {
            request { url = "https://example.test/first" }
            assertEquals("https://example.test/first", response { responseBody })
            preparedRequest.url = "https://example.test/next"
            assertEquals("https://example.test/first", response { responseBody })
            assertEquals("https://example.test/next", scrape().responseBody)
        }
    }

    @Test
    fun concurrentGetReadersShareTheSameResponse() = runTest {
        var calls = 0
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val scraper = Scraper(fetcher {
            calls++
            started.complete(Unit)
            release.await()
            reply("ok")
        })
        val first = async { scraper.response { this } }
        started.await()
        val second = async { scraper.response { this } }
        release.complete(Unit)
        assertSame(first.await(), second.await())
        assertEquals(1, calls)
    }

    @Test
    fun failedFetchNeedsAnExplicitRetryButFailedProjectionDoesNot() = runTest {
        var calls = 0
        val failure = IllegalArgumentException("offline")
        skrape(fetcher {
            calls++
            if (calls == 1) throw failure
            reply("ok")
        }) {
            repeat(2) {
                assertSame(failure, assertFailsWith<IllegalArgumentException> { response { responseBody } })
            }
            assertEquals(1, calls)
            scrape()
            assertFailsWith<IllegalStateException> { response { error("bad projection") } }
            assertEquals("ok", response { responseBody })
            assertEquals(2, calls)
        }
    }

    @Test
    fun cancelledFetchIsNotRetriedByTheNextReader() = runTest {
        val started = CompletableDeferred<Unit>()
        var calls = 0
        val scraper = Scraper(fetcher {
            calls++
            if (calls == 1) {
                started.complete(Unit)
                awaitCancellation()
            }
            reply("retry")
        })
        val first = launch { scraper.response { responseBody } }
        started.await()
        first.cancelAndJoin()
        assertFailsWith<CancellationException> { scraper.response { responseBody } }
        assertEquals(1, calls)
        assertEquals("retry", scraper.scrape().responseBody)
    }

    private fun reply(body: String) =
        SkrapeResponse(body, SkrapeResponse.Status(200, "OK"), null, emptyMap(), cookies = emptyList())

    @Test
    fun extractsIntoAValueWithARequiredConstructorArgument() = runTest {
        val result = skrape(fetcher { request ->
            SkrapeResponse(request.url, SkrapeResponse.Status(200, "OK"), null, emptyMap(), cookies = emptyList())
        }) {
            request { url = "https://example.test/" }
            extractIt({ StringBuilder("URL: ") }) { it.append(responseBody) }.toString()
        }
        assertEquals("URL: https://example.test/", result)
    }

    @Test
    fun cancelsTheUnderlyingFetch() = runTest {
        val started = CompletableDeferred<Unit>()
        var ended = false
        val scraping = launch {
            skrape(fetcher {
                try {
                    started.complete(Unit)
                    awaitCancellation()
                } finally {
                    ended = true
                }
            }) {
                response { responseBody }
            }
        }
        started.await()
        scraping.cancelAndJoin()
        assertTrue(ended)
    }

    private fun fetcher(block: suspend (Request) -> SkrapeResponse): Fetcher<Request> =
        object : Fetcher<Request> {
            override val requestBuilder: Request get() = Request()
            override suspend fun fetch(request: Request): SkrapeResponse = block(request)
        }
}
