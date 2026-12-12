package it.skrape.browser

import it.skrape.fetcher.response
import it.skrape.fetcher.skrapeBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

class BrowserBackendTest {
    @Test
    fun preservesRepeatedHeadersThroughFetcherBridge() {
        val backend = BrowserBackend { request ->
            BrowserSnapshot(
                html = "<title>Fixture</title>",
                url = request.url,
                navigation = Navigation(
                    status = 200,
                    headers = listOf("X-Trace" to "first", "x-trace" to "second"),
                ),
            )
        }

        val values = skrapeBlocking(backend.asFetcher()) {
            request { url = "https://example.test/" }
            response { httpHeaderValues("X-Trace") }
        }

        assertEquals(listOf("first", "second"), values)
    }
}
