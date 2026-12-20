package it.skrape.consumer

import it.skrape.core.htmlDocument
import it.skrape.fetcher.response
import it.skrape.fetcher.skrapeBlocking
import strikt.api.expectThat
import strikt.assertions.isEqualTo
import org.junit.jupiter.api.Test

class PublishedBlockingTest {
    @Test
    fun readsTheTitleWithTheDefaultBlockingClient() {
        val title = skrapeBlocking {
            request { url = "http://127.0.0.1:18765/page" }
            response { htmlDocument { titleText } }
        }

        expectThat(title).isEqualTo("Published library")
    }
}
