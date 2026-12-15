package it.skrape.test

import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.UnsupportedBrowserOption
import it.skrape.browser.asFetcher
import it.skrape.fetcher.proxyConfig
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.contains
import strikt.assertions.isEqualTo
import strikt.assertions.isTrue
import java.net.HttpURLConnection.HTTP_OK
import java.net.HttpURLConnection.HTTP_PROXY_AUTH
import java.net.HttpURLConnection.HTTP_UNAUTHORIZED
import kotlin.time.Duration.Companion.seconds

/** Network contract for browsers with HTTP proxy authentication and scoped request headers. */
public open class BrowserProxyContract(private val backend: BrowserBackend) {
    @Test
    public fun authenticatesTheProxyThroughoutAnInteractiveRender(): Unit = runBlocking {
        ProxyFixture("account_c_de_s_123", "sample@%:pass").use { fixture ->
            val page = fixture.request("/redirect").apply {
                headers { "X-Site" to "catalogue" }
                actions {
                    waitFor("#ready")
                    click("#next")
                    waitFor("#result")
                }
            }
            val result = backend.asFetcher().fetch(page)
            expectThat(result.baseUri).isEqualTo(fixture.url + "/result")
            for (path in listOf("/redirect", "/page", "/script.js", "/data", "/result")) {
                expectThat(fixture.proxyRequests.map { it.path }).contains(path)
                val origin = fixture.originRequests.first { it.path == path }
                expectThat(origin.headers["x-site"]).isEqualTo("catalogue")
                expectThat("proxy-authorization" !in origin.headers).isTrue()
            }
        }
    }

    @Test
    public fun keepsHeadersOnTheOriginalOriginAcrossRedirectsAndScripts(): Unit = runBlocking {
        ProxyFixture().use { fixture ->
            val result = backend.render(fixture.request("/cross").apply {
                headers {
                    "X-Site" to "catalogue"
                    "Authorization" to "Bearer site-token"
                }
                actions { waitFor("#ready") }
            })
            expectThat(result.url).isEqualTo(fixture.otherUrl + "/page")
            val hits = fixture.originRequests
            expectThat(hits.map { it.path }).contains("/data")
            expectThat(hits.filter { it.headers["x-site"] != null }.map { it.path }).isEqualTo(listOf("/cross"))
            expectThat(hits.filter { it.headers["authorization"] != null }.map { it.path }).isEqualTo(listOf("/cross"))
        }
    }

    @Test
    public fun neverAnswersAnOriginChallengeWithProxyCredentials(): Unit = runBlocking {
        ProxyFixture("user", "password").use { fixture ->
            val response = runCatching { backend.render(fixture.request("/unauthorized")) }
            // Some browsers reject a navigation when the origin requests authentication.
            response.onSuccess { expectThat(it.navigation?.status).isEqualTo(HTTP_UNAUTHORIZED) }
            response.onFailure { expectThat(it is BrowserFailure).isTrue() }
            expectThat(fixture.originRequests.map { it.path }).contains("/unauthorized")
            expectThat(fixture.originRequests.none { "authorization" in it.headers }).isTrue()
        }
    }

    @Test
    public fun rejectsIncorrectCredentialsWithoutTryingTheOrigin(): Unit = runBlocking {
        ProxyFixture("user", "password").use { fixture ->
            val request = BrowserRequest(fixture.url + "/ok", timeout = 20.seconds).apply {
                proxy {
                    host = fixture.host
                    port = fixture.port
                    username = fixture.username
                    password = "wrong-password"
                }
            }
            val accepted = async { backend.render(fixture.request("/result")) }
            val response = runCatching { backend.render(request) }
            expectThat(accepted.await().navigation?.status).isEqualTo(HTTP_OK)
            response.onSuccess { expectThat(it.navigation?.status).isEqualTo(HTTP_PROXY_AUTH) }
            response.onFailure {
                expectThat(it is BrowserFailure && "wrong-password" !in it.stackTraceToString()).isTrue()
            }
            expectThat(fixture.proxyRequests.any { it.path == "/ok" && "proxy-authorization" in it.headers }).isTrue()
            expectThat(fixture.originRequests.none { it.path == "/ok" }).isTrue()
        }
    }

    @Test
    public fun attemptsConnectAndPreservesCertificateValidation(): Unit = runBlocking {
        ProxyFixture("user", "password").use { fixture ->
            val request = fixture.request("/ok").copy(url = fixture.secureUrl + "/ok")
            expectThrows<BrowserFailure> { backend.render(request) }
            expectThat(fixture.proxyRequests.any { it.method == "CONNECT" && "proxy-authorization" in it.headers })
                .isTrue()
            expectThat(fixture.originRequests.isEmpty()).isTrue()
        }
    }

    @Test
    public fun isolatesParallelRendersAndTheNextUnproxiedRequest(): Unit = runBlocking {
        ProxyFixture("alice", "one").use { first ->
            ProxyFixture("bob", "two").use { second ->
                val a = async { backend.render(first.request("/page")) }
                val b = async { backend.render(second.request("/ok")) }
                expectThat(a.await().navigation?.status).isEqualTo(HTTP_OK)
                expectThat(b.await().navigation?.status).isEqualTo(HTTP_OK)
                expectThat(first.originRequests.map { it.path }).contains("/page")
                expectThat(second.originRequests.map { it.path }).contains("/ok")
                val direct = BrowserRequest(first.directUrl + "/ok", timeout = 20.seconds)
                expectThat(backend.render(direct).navigation?.status).isEqualTo(HTTP_OK)
                expectThat(first.proxyRequests.none { it.path == "/ok" }).isTrue()
            }
        }
    }

    @Test
    public fun neverFallsBackToDirectNavigation(): Unit = runBlocking {
        ProxyFixture().use { fixture ->
            val closed = ProxyFixture().use { it.endpoint }
            val request = BrowserRequest(fixture.directUrl + "/ok", timeout = 20.seconds).apply { proxy = closed }
            expectThrows<BrowserFailure> { backend.render(request) }
            expectThat(fixture.originRequests.isEmpty()).isTrue()
        }
    }

    @Test
    public fun rejectsUnsupportedTunnelHeadersBeforeRendering(): Unit = runBlocking {
        val request = BrowserRequest("https://example.test/").apply {
            proxy {
                host = "localhost"
                port = 3128
                connectHeaders { "X-Route" to "internal" }
            }
        }
        expectThrows<UnsupportedBrowserOption> { backend.render(request) }
    }

    private fun ProxyFixture.request(path: String): BrowserRequest {
        val gateway = proxyConfig {
            host = this@request.host
            port = this@request.port
            username = this@request.username
            password = this@request.password
        }
        return BrowserRequest(url + path, timeout = 20.seconds, proxyConfig = gateway)
    }
}
