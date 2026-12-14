package it.skrape.fetcher

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ScraperTest {
    @Test
    fun extractsIntoAValueWithARequiredConstructorArgument() = runTest {
        val result = skrape(fetcher { request ->
            Result(request.url, Result.Status(200, "OK"), null, emptyMap(), cookies = emptyList())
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

    private fun fetcher(block: suspend (Request) -> Result): NonBlockingFetcher<Request> =
        object : NonBlockingFetcher<Request> {
            override val requestBuilder: Request get() = Request()
            override suspend fun fetch(request: Request): Result = block(request)
        }
}
