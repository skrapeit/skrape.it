package it.skrape.consumer

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import it.skrape.fetcher.AsyncFetcher
import it.skrape.fetcher.Request
import kotlin.test.Test
import kotlinx.coroutines.runBlocking
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.isEqualTo

class PublishedClientTest {
    @Test
    fun injectedClientControlsRedirectsAndRemainsUsableAfterTimeout() {
        val server = "http://127.0.0.1:18765"
        val client = HttpClient {
            followRedirects = false
            install(HttpTimeout)
        }
        try {
            val fetcher = AsyncFetcher.withClient(client)
            val redirect = Request(url = "$server/redirect")
            val status = runBlocking { fetcher.fetch(redirect).responseStatus.code }
            expectThat(status).isEqualTo(302)
            expectThrows<HttpRequestTimeoutException> {
                fetcher.fetch(Request(url = "$server/slow", timeout = 250))
            }
            expectThat(runBlocking { client.get("$server/page").status.value }).isEqualTo(200)
        } finally {
            client.close()
        }
    }
}
