package it.skrape.test

import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.isEmpty
import strikt.assertions.isEqualTo
import java.net.InetSocketAddress
import java.net.ProxySelector
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

class ProxyFixtureTest {
    @Test
    fun refusesOtherHostsAndChallengesMissingCredentialsBeforeForwarding() {
        ProxyFixture().use { fixture ->
            expectThat(fixture.get("http://unknown.test/")).isEqualTo(403)
            expectThat(fixture.originRequests).isEmpty()
        }
        ProxyFixture("account", "fixture").use { fixture ->
            expectThat(fixture.get(fixture.url)).isEqualTo(407)
            expectThat(fixture.originRequests).isEmpty()
        }
    }

    @Test
    fun recordsAnHttpForwardAndAnEncryptedTunnelSeparately() {
        ProxyFixture().use { fixture ->
            expectThat(fixture.get(fixture.url + "/unauthorized")).isEqualTo(401)
            expectThat(fixture.get(fixture.secureUrl + "/ok")).isEqualTo(200)
            expectThat(fixture.proxyRequests.map { it.method }).isEqualTo(listOf("GET", "CONNECT"))
            expectThat(fixture.originRequests.map { it.path }).isEqualTo(listOf("/unauthorized", "/ok"))
        }
    }

    private fun ProxyFixture.get(url: String): Int {
        val client = HttpClient.newBuilder()
            .proxy(ProxySelector.of(InetSocketAddress(host, port)))
            .sslContext(sslContext)
            .build()
        val request = HttpRequest.newBuilder(URI(url)).timeout(Duration.ofSeconds(5)).build()
        return client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode()
    }
}
