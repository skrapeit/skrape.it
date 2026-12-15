package it.skrape.consumer

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import it.skrape.SkrapeTimeoutException
import it.skrape.fetcher.HttpFetcher
import it.skrape.fetcher.Request
import kotlin.test.Test
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.cause
import strikt.assertions.isA
import strikt.assertions.isEqualTo
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

class PublishedClientTest {
    @Test
    fun injectedClientControlsRedirectsAndRemainsUsableAfterTimeout() {
        val server = "http://127.0.0.1:18765"
        val client = HttpClient {
            followRedirects = false
            install(HttpTimeout)
        }
        try {
            val fetcher = HttpFetcher.withClient(client)
            val redirect = Request(url = "$server/redirect")
            val status = runBlocking { fetcher.fetch(redirect).responseStatus.code }
            expectThat(status).isEqualTo(302)
            expectThrows<IllegalArgumentException> {
                fetcher.fetch(redirect.copy(timeout = Duration.INFINITE))
            }
            expectThrows<SkrapeTimeoutException> {
                fetcher.fetch(Request(url = "$server/slow", timeout = 250.milliseconds))
            }.cause.isA<HttpRequestTimeoutException>()
            expectThrows<TimeoutCancellationException> {
                withTimeout(250.milliseconds) { fetcher.fetch(Request(url = "$server/slow")) }
            }
            expectThat(runBlocking { client.get("$server/page").status.value }).isEqualTo(200)
        } finally {
            client.close()
        }
    }
}
