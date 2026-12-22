package it.skrape.consumer

import it.skrape.core.htmlDocument
import it.skrape.fetcher.response
import it.skrape.fetcher.skrapeBlocking
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.isEqualTo

class PublishedBlockingTest {
    @Test
    fun readsTheTitleAndMetadataAfterARedirect() {
        val host = "http://127.0.0.1:18765"
        val page = skrapeBlocking {
            request { url = "$host/redirect" }
            response { this }
        }

        expectThat(page.baseUri).isEqualTo("$host/redirected/page")
        expectThat(page.htmlDocument { titleText }).isEqualTo("Published library")
        expectThat(page.headerValues("x-trace")).isEqualTo(listOf("first", "second"))
        expectThat(page.cookies.associate { it.name to it.value }).isEqualTo(mapOf("first" to "one", "second" to "two"))
    }
}
