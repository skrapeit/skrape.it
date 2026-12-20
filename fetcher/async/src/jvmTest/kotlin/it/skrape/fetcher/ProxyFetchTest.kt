package it.skrape.fetcher

import io.ktor.client.HttpClient
import it.skrape.SkrapeTimeoutException
import it.skrape.test.ProxyFixture
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.contains
import strikt.assertions.isEmpty
import strikt.assertions.isEqualTo
import strikt.assertions.isFalse
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.milliseconds

class ProxyFetchTest {
    @Test
    suspend fun `blocking fetch follows redirects through a local proxy and shares its result`() {
        ProxyFixture().use { fixture ->
            skrapeBlocking {
                request {
                    url = "${fixture.url}/redirect"
                    proxy = fixture.endpoint
                }
                expectThat(response { status.code }).isEqualTo(200)
                expectThat(response { body }).contains("Fixture")
            }
            val redirect = Request(url = "${fixture.url}/redirect", followRedirects = false).apply {
                proxy = fixture.endpoint
            }
            expectThat(HttpFetcher.fetch(redirect).status.code).isEqualTo(302)
            expectThat(fixture.originRequests.map { it.path }).isEqualTo(listOf("/redirect", "/page", "/redirect"))
            expectThat(fixture.proxyRequests.size).isEqualTo(3)
        }
    }

    @Test
    suspend fun `parallel credentials remain isolated on a shared endpoint`(): Unit = coroutineScope {
        ProxyFixture("name_c_de_s_123", "pass:@%").use { fixture ->
            val first = Request(url = "${fixture.url}/ok", proxyConfig = fixture.gateway())
            val second = first.copy(proxyConfig = fixture.gateway(secret = "different"))
            val results = listOf(first, second, first).map { request ->
                async { HttpFetcher.fetch(request).status.code }
            }.awaitAll()
            expectThat(results).isEqualTo(listOf(200, 407, 200))
            val challenge = HttpFetcher.fetch(first.copy(url = "${fixture.url}/unauthorized"))
            expectThat(challenge.status.code).isEqualTo(401)
            expectThat(fixture.originRequests.size).isEqualTo(3)
            expectThat(fixture.originRequests.any {
                "proxy-authorization" in it.headers || "authorization" in it.headers
            }).isFalse()
            expectThat(HttpFetcher.fetch(Request(url = "${fixture.directUrl}/ok")).status.code).isEqualTo(200)
            expectThat(fixture.proxyRequests.size).isEqualTo(4)
        }
    }

    @Test
    suspend fun `CONNECT carries credentials and per-route headers exclusively on the tunnel handshake`() {
        ProxyFixture("user", "secret").use { fixture ->
            fixture.trustedClients().use { clients ->
                coroutineScope {
                    listOf("east", "west").map { route ->
                        async {
                            val config = fixture.gateway(route = route)
                            val request = Request(url = "${fixture.secureUrl}/redirect", proxyConfig = config)
                            expectThat(clients.fetch(request, config).status.code).isEqualTo(200)
                        }
                    }.awaitAll()
                }
                expectThat(fixture.proxyRequests.all { it.method == "CONNECT" }).isEqualTo(true)
                expectThat(fixture.proxyRequests.map { it.headers["x-route"] }.toSet()).isEqualTo(setOf("east", "west"))
                expectThat(fixture.originRequests.count { it.path == "/page" }).isEqualTo(2)
                expectThat(fixture.originRequests.any {
                    "proxy-authorization" in it.headers || "x-route" in it.headers
                }).isFalse()
            }
        }
    }

    @Test
    fun `a failed tunnel exposes neither credentials nor route headers`() {
        ProxyFixture("user", "secret").use { fixture ->
            val config = fixture.gateway(secret = "private-password", route = "private-route")
            val request = Request(url = "${fixture.secureUrl}/page", proxyConfig = config)
            val error = expectThrows<FetchException> { HttpFetcher.fetch(request) }
            error.get { stackTraceToString().contains("private-") }.isFalse()
            expectThat(fixture.proxyRequests.single().method).isEqualTo("CONNECT")
            expectThat(fixture.originRequests).isEmpty()
        }
    }

    @Test
    suspend fun `CONNECT headers cannot follow an HTTPS downgrade`() {
        ProxyFixture().use { fixture ->
            fixture.trustedClients().use { clients ->
                val config = fixture.gateway(route = "private")
                val request = Request(url = "${fixture.secureUrl}/cross", proxyConfig = config)
                expectThat(clients.fetch(request, config).status.code).isEqualTo(302)
                expectThat(fixture.proxyRequests.single().method).isEqualTo("CONNECT")
                expectThat(fixture.originRequests.single().path).isEqualTo("/cross")
                expectThat("x-route" in fixture.originRequests.single().headers).isFalse()
            }
        }
    }

    @Test
    fun `tunnelling keeps the normal destination certificate checks`() {
        ProxyFixture("user", "secret").use { fixture ->
            val request = Request(url = "${fixture.secureUrl}/ok", proxyConfig = fixture.gateway())
            expectThrows<FetchException> { HttpFetcher.fetch(request) }
            expectThat(fixture.proxyRequests.single().method).isEqualTo("CONNECT")
            expectThat(fixture.originRequests).isEmpty()
        }
    }

    @Test
    suspend fun `SOCKS5 resolves HTTP and HTTPS target names at the proxy`() {
        ProxyFixture().use { fixture ->
            val request = Request(url = "${fixture.url}/ok").apply { proxy = fixture.socksEndpoint }
            expectThat(HttpFetcher.fetch(request).body).isEqualTo("ok")
            fixture.trustedClients().use { clients ->
                val secure = request.copy(url = "${fixture.secureUrl}/ok")
                expectThat(clients.fetch(secure, requireNotNull(secure.proxyConfig)).body).isEqualTo("ok")
            }
            expectThat(fixture.proxyRequests.map { it.method }).isEqualTo(listOf("SOCKS5", "SOCKS5"))
            expectThat(fixture.proxyRequests.map { it.path }).isEqualTo(listOf("origin.test:80", "origin.test:443"))
        }
    }

    @Test
    suspend fun `eviction retires a client only after its active fetch`(): Unit = coroutineScope {
        ProxyFixture().use { fixture ->
            val acquired = CompletableDeferred<Unit>()
            val resume = CountDownLatch(1)
            var created = 0
            ProxyClients(capacity = 1) {
                if (++created == 1) addInterceptor { chain ->
                    acquired.complete(Unit)
                    check(resume.await(10, TimeUnit.SECONDS))
                    chain.proceed(chain.request())
                }
            }.use { clients ->
                val config = fixture.gateway()
                val request = Request(url = "${fixture.url}/ok", proxyConfig = config)
                val first = async { clients.fetch(request, config) }
                withTimeout(5_000) { acquired.await() }
                try {
                    repeat(2) { clients.fetch(request.copy(followRedirects = false), config) }
                    expectThat(created).isEqualTo(2)
                } finally {
                    resume.countDown()
                }
                expectThat(first.await().status.code).isEqualTo(200)
                clients.fetch(request, config)
                expectThat(created).isEqualTo(3)
            }
        }
    }

    @Test
    suspend fun `caller owned client stays reusable and explicit headers take precedence`() {
        ProxyFixture().use { fixture ->
            HttpClient().use { client ->
                val fetcher = HttpFetcher.withClient(client)
                val request = fetcher.requestBuilder.apply {
                    url = "${fixture.directUrl}/ok"
                    authentication = bearer("default")
                }
                fetcher.fetch(request)
                fetcher.fetch(request.copy(headers = mapOf("authorization" to "Bearer custom", "user-agent" to "app")))
                val headers = fixture.originRequests.map { it.headers }
                expectThat(headers.map { it["authorization"] }).isEqualTo(listOf("Bearer default", "Bearer custom"))
                expectThat(headers.last()["user-agent"]).isEqualTo("app")
            }
        }
    }

    @Test
    fun `rejects conflicts and unsupported settings before connecting`() {
        ProxyFixture().use { fixture ->
            val request = Request(url = "${fixture.url}/ok", proxyConfig = fixture.gateway())
            HttpClient().use { client ->
                expectThrows<IllegalArgumentException> { HttpFetcher.withClient(client).fetch(request) }
            }
            expectThrows<IllegalArgumentException> {
                HttpFetcher.fetch(request.copy(headers = mapOf("pRoXy-Authorization" to "reserved")))
            }
            expectThrows<IllegalArgumentException> {
                HttpFetcher.fetch(request.copy(proxyConfig = fixture.gateway(route = "private")))
            }
            expectThrows<UnsupportedOperationException> {
                HttpFetcher.fetch(request.apply {
                    proxy {
                        protocol = ProxyProtocol.SOCKS5
                        host = fixture.host
                        port = fixture.port
                        username = "user"
                        password = "secret"
                    }
                })
            }
            expectThat(fixture.proxyRequests).isEmpty()
            expectThat(fixture.originRequests).isEmpty()
        }
    }

    @Test
    fun `unreachable proxy never falls back to the origin`() {
        ProxyFixture().use { fixture ->
            val port = ServerSocket(0).use { it.localPort }
            val request = Request(url = "${fixture.directUrl}/ok").apply { proxy = "http://127.0.0.1:$port" }
            expectThrows<FetchException> { HttpFetcher.fetch(request) }
            expectThat(fixture.originRequests).isEmpty()
        }
    }

    @Test
    suspend fun `timeouts and cancellation preserve a reusable route`() {
        ProxyFixture().use { fixture ->
            val request = Request(url = "${fixture.url}/slow", proxyConfig = fixture.gateway())
            expectThrows<SkrapeTimeoutException> { HttpFetcher.fetch(request.copy(timeout = 200.milliseconds)) }
            expectThrows<TimeoutCancellationException> { withTimeout(200) { HttpFetcher.fetch(request) } }
            expectThat(HttpFetcher.fetch(request.copy(url = "${fixture.url}/ok")).status.code).isEqualTo(200)
        }
    }

    private fun ProxyFixture.trustedClients() = ProxyClients {
        sslSocketFactory(sslContext.socketFactory, trustManager)
    }

    private fun ProxyFixture.gateway(secret: String? = password, route: String? = null) = proxyConfig {
        host = this@gateway.host
        port = this@gateway.port
        username = this@gateway.username
        password = secret
        if (route != null) connectHeaders { "X-Route" to route }
    }
}
