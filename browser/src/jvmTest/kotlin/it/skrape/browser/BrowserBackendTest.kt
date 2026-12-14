package it.skrape.browser

import it.skrape.fetcher.response
import it.skrape.fetcher.skrapeBlocking
import kotlin.test.Test
import strikt.api.expectThat
import strikt.assertions.isEqualTo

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

        expectThat(values).isEqualTo(listOf("first", "second"))
    }
}
