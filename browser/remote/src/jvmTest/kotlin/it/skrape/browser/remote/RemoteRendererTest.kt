package it.skrape.browser.remote

import com.sun.net.httpserver.HttpServer
import it.skrape.browser.BrowserAction
import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserCapabilities
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.BrowserStep
import it.skrape.browser.BrowserSupport
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.Key
import it.skrape.browser.Navigation
import it.skrape.browser.NavigationCapabilities
import it.skrape.browser.UnsupportedBrowserAction
import it.skrape.browser.UnsupportedBrowserOption
import it.skrape.browser.htmlunit.HtmlUnitBackend
import it.skrape.fetcher.proxyConfig
import it.skrape.test.ProxyFixture
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import it.skrape.fetcher.Cookie
import it.skrape.fetcher.Domain
import it.skrape.fetcher.Expires
import it.skrape.fetcher.SameSite
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.contains
import strikt.assertions.isEqualTo
import strikt.assertions.isNotNull
import strikt.assertions.message
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class RemoteRendererTest {
    @Test
    suspend fun onlyAuthorizedNamesSelectServerOwnedRoutes() {
        ProxyFixture("first", "private").use { first ->
            ProxyFixture("second", "private").use { second ->
                withRenderer(
                    HtmlUnitBackend(),
                    allowRequest = { it.proxyProfile != "denied" && it.proxyConfig == null },
                    proxies = {
                        register("east", first.route())
                        register("west", second.route())
                        register("denied", first.route())
                    },
                ) { endpoint ->
                    val remote = RemoteBackend(endpoint, TOKEN)
                    for (name in listOf("denied", "missing")) {
                        expectThrows<BrowserFailure> {
                            remote.render(BrowserRequest(first.url, proxyProfile = name))
                        }.message.isNotNull().contains("403")
                    }
                    coroutineScope {
                        listOf("east", "west").map { name ->
                            async {
                                val input = BrowserRequest("${first.url}/$name", timeout = 15.seconds)
                                val result = remote.render(input.apply { proxyProfile = name })
                                expectThat(result.navigation?.status).isEqualTo(200)
                            }
                        }.awaitAll()
                    }
                    expectThat(first.originRequests.map { it.path }).isEqualTo(listOf("/east"))
                    expectThat(second.originRequests.map { it.path }).isEqualTo(listOf("/west"))
                }
            }
        }
    }

    @Test
    fun rejectsAnUnsupportedProfileBeforeCallingTheRenderer() {
        val route = proxyConfig { host = "localhost"; port = 8080 }
        withRenderer({ error("must not render") }, proxies = { register("internal", route) }) { endpoint ->
            val remote = RemoteBackend(endpoint, TOKEN)
            expectThrows<UnsupportedBrowserOption> { remote.render(BrowserRequest(TARGET, proxyProfile = "internal")) }
        }
    }

    private fun ProxyFixture.route() = proxyConfig {
        host = this@route.host
        port = this@route.port
        username = this@route.username
        password = this@route.password
    }

    @Test
    suspend fun rendersTheSameActionsAndMetadataOnTheServer() {
        val request = BrowserRequest(TARGET).apply {
            actions {
                waitFor("#ready")
                fill("input", "Kotlin")
                click("button")
                press(Key.Enter)
                javascript("document.title = 'remote'")
            }
        }
        val page = BrowserSnapshot(
            "<title>remote</title>",
            "$TARGET/result",
            Navigation(
                status = 418,
                statusText = "Teapot",
                headers = listOf("X-Trace" to "first", "X-Trace" to "second"),
                cookies = listOf(
                    Cookie(
                        name = "session",
                        value = "abc",
                        expires = Expires.Date("Wed, 21 Oct 2037 07:28:00 GMT"),
                        maxAge = 80,
                        domain = Domain("example.test", true),
                        path = "/form",
                        sameSite = SameSite.STRICT,
                        secure = true,
                        httpOnly = true,
                    ),
                    Cookie("sessionOnly", "xyz", Expires.Session, null, Domain("example.test", false)),
                ),
                responseUrl = "$TARGET/result",
            ),
        )
        withRenderer({ received ->
            expectThat(received).isEqualTo(request)
            page
        }) { endpoint ->
            expectThat(RemoteBackend(endpoint, TOKEN).render(request)).isEqualTo(page)
        }
    }

    @Test
    fun serverChecksTheWholeSequenceBeforeRendering() {
        var calls = 0
        val backend = object : BrowserBackend {
            override fun capabilities(steps: List<BrowserStep>) =
                BrowserCapabilities("Fixture", actions = setOf(BrowserAction.CLICK))

            override suspend fun render(request: BrowserRequest): BrowserSnapshot {
                calls++
                return BrowserSnapshot("done", request.url)
            }
        }
        withRenderer(backend) { endpoint ->
            val remote = RemoteBackend(endpoint, TOKEN)
            expectThat(remote.capabilities().navigation)
                .isEqualTo(NavigationCapabilities(BrowserSupport.UNKNOWN))
            val request = BrowserRequest(TARGET).apply {
                actions {
                    click("button")
                    press(Key.Enter)
                }
            }
            expectThrows<UnsupportedBrowserAction> { remote.render(request) }
                .message.isNotNull().contains("step 2 (PRESS)")
            expectThat(calls).isEqualTo(0)
        }
    }

    @Test
    fun rejectsUnauthorizedAndForbiddenRequests() = withRenderer({ error("This backend must not run") }) { endpoint ->
        val request = BrowserRequest(TARGET)
        expectThrows<BrowserFailure> {
            RemoteBackend(endpoint).render(request)
        }.message.isNotNull().contains("401")

        expectThrows<BrowserFailure> {
            RemoteBackend(endpoint, TOKEN).render(request.copy(url = "https://other.example"))
        }.message.isNotNull().contains("403")
    }

    @Test
    suspend fun rendersTheValidatedRequestEvenIfThePolicyModifiesItsCopy() {
        val request = BrowserRequest(TARGET).apply { actions { click("button") } }
        withRenderer(
            backend = { received ->
                expectThat(received).isEqualTo(request)
                BrowserSnapshot("ok", received.url)
            },
            allowRequest = {
                it.url = "https://other.example"
                it.steps = emptyList()
                true
            },
        ) { endpoint ->
            val page = RemoteBackend(endpoint, TOKEN).render(request)
            expectThat(page.url).isEqualTo(TARGET)
        }
    }

    @Test
    suspend fun acceptsTheTimeoutLimitAndRejectsLongerTimeouts() =
        withRenderer({ BrowserSnapshot("ok", it.url) }) { endpoint ->
            val client = RemoteBackend(endpoint, TOKEN)
            val request = BrowserRequest(TARGET, timeout = 30.seconds)
            expectThat(client.render(request).html).isEqualTo("ok")
            expectThrows<BrowserFailure> {
                client.render(request.copy(timeout = 30_001.milliseconds))
            }.message.isNotNull().contains("400")
        }

    @Test
    fun rendererEnforcesTheDeadlineForCooperativeBackends() = withRenderer({
        delay(10_000)
        error("The renderer must cancel this backend")
    }) { endpoint ->
        expectThrows<BrowserTimeout> {
            RemoteBackend(endpoint, TOKEN).render(BrowserRequest(TARGET, timeout = 100.milliseconds))
        }
    }

    @Test
    fun rejectsInvalidConfigurationBeforeStartingTheServer() {
        val backend = BrowserBackend { error("must not render") }
        expectThrows<IllegalArgumentException> { RemoteBackend(TARGET, " ") }
        expectThrows<IllegalArgumentException> { RemoteRenderer(backend, "", { true }) }
        expectThrows<IllegalArgumentException> { RemoteRenderer(backend, TOKEN, { true }, maxConcurrentRenders = 0) }
        val route = proxyConfig { host = "localhost"; port = 8080 }
        expectThrows<IllegalArgumentException> {
            RemoteRenderer(backend, TOKEN, { true }) {
                register("east", route)
                register("east", route)
            }
        }
    }

    @Test
    fun olderClientsCanStillSubmitV1WithoutNegotiation() {
        val received = CopyOnWriteArrayList<BrowserRequest>()
        withRenderer({ request ->
            received += request
            BrowserSnapshot("done", request.url)
        }) { endpoint ->
            // Keep the fixture independent of today's encoder, including tolerated per-step fields.
            val submit = """{"type":"click","selector":"#submit","label":"continue"}"""
            val v1 = """{"version":1,"url":"$TARGET","timeoutMillis":5000,"steps":[$submit]}"""
            val response = HttpClient.newHttpClient().post(endpoint, v1)
            expectThat(response.statusCode()).isEqualTo(200)
            val expected = Json.parseToJsonElement("""{"version":1,"url":"$TARGET","html":"done"}""")
            expectThat(Json.parseToJsonElement(response.body())).isEqualTo(expected)
            expectThat(received.single()).isEqualTo(BrowserRequest(TARGET, listOf(BrowserStep.Click("#submit"))))
        }
    }

    @Test
    fun rejectsUnknownRemoteOperationsBeforeAnEarlierSubmit() {
        val renders = AtomicInteger()
        withRenderer({ request ->
            renders.incrementAndGet()
            BrowserSnapshot("done", request.url)
        }) { endpoint ->
            val client = HttpClient.newHttpClient()
            val body = """
                {"version":1,"url":"$TARGET","timeoutMillis":5000,
                 "steps":[{"type":"click","selector":"#submit"},{"type":"private","value":"secret"}]}
            """.trimIndent()
            val error = client.post(endpoint, body)
            expectThat(error.statusCode()).isEqualTo(422)
            expectThat(error.body()).isEqualTo("1")
            val v3 = """
                {"version":3,"url":"$TARGET","timeoutMillis":5000,"steps":[{"type":"click","selector":"#submit"}]}
            """.trimIndent()
            expectThat(client.post(endpoint, v3).statusCode()).isEqualTo(400)
            expectThat(renders.get()).isEqualTo(0)
        }
    }

    @Test
    fun rejectsMalformedRequestsAndUnsupportedProtocolVersions() =
        withRenderer({ error("This backend must not run") }) { endpoint ->
            val client = HttpClient.newHttpClient()
            val request = HttpRequest.newBuilder(URI(endpoint)).header("Authorization", "Bearer $TOKEN")
            val get = client.send(request.build(), HttpResponse.BodyHandlers.discarding())
            expectThat(get.statusCode()).isEqualTo(405)
            expectThat(get.headers().firstValue("Allow").orElse("")).isEqualTo("POST")
            fun post(body: String) = client.post(endpoint, body).statusCode()
            val limit = "é".repeat(32 * 1024)
            expectThat(post(limit)).isEqualTo(400)
            expectThat(post(limit + "x")).isEqualTo(413)
            for (body in listOf("{}", "{", """{"version":2,"url":"$TARGET","timeoutMillis":5000,"steps":[]}""")) {
                expectThat(post(body)).isEqualTo(400)
            }
        }

    private fun HttpClient.post(endpoint: String, body: String) = send(
        HttpRequest.newBuilder(URI(endpoint)).header("Authorization", "Bearer $TOKEN")
            .POST(HttpRequest.BodyPublishers.ofString(body)).build(),
        HttpResponse.BodyHandlers.ofString(),
    )

    private inline fun withRenderer(
        backend: BrowserBackend,
        noinline allowRequest: (BrowserRequest) -> Boolean = { it.url == TARGET },
        noinline proxies: ProxyProfiles.() -> Unit = {},
        block: (String) -> Unit,
    ) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val executor = Executors.newCachedThreadPool()
        server.executor = executor
        server.createContext("/render", RemoteRenderer(backend, TOKEN, allowRequest, proxies = proxies))
        server.start()
        try {
            block("http://127.0.0.1:${server.address.port}/render")
        } finally {
            server.stop(0)
            executor.shutdownNow()
        }
    }
}

private const val TARGET = "https://example.test"
private const val TOKEN = "remote-fixture"
