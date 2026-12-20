package it.skrape.browser.playwright

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import it.skrape.browser.BrowserActions
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSupport
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.Key
import it.skrape.browser.NavigationCapabilities
import it.skrape.browser.UnsupportedBrowserOption
import it.skrape.browser.htmlDocument
import it.skrape.browser.skrape
import it.skrape.fetcher.ProxyProtocol
import it.skrape.test.BrowserProxyContract
import it.skrape.test.ProxyFixture
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode.SAME_THREAD
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.Executors
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.contains
import strikt.assertions.isA
import strikt.assertions.isEqualTo
import strikt.assertions.isFailure
import strikt.assertions.isNotEmpty
import strikt.assertions.isNotNull
import strikt.assertions.isNull
import strikt.assertions.isTrue
import strikt.assertions.message
import kotlin.time.Duration.Companion.seconds

class PlaywrightConfigurationTest {
    @Test
    fun rejectsAuthenticatedSocksBeforeProvisioning() {
        val request = BrowserRequest("https://example.test/").apply {
            proxy {
                protocol = ProxyProtocol.SOCKS5
                host = "localhost"
                port = 1080
                username = "fixture"
                password = "secret"
            }
        }
        expectThrows<UnsupportedBrowserOption> {
            PlaywrightBackend(Path.of("missing")).render(request)
        }
    }

    @Test
    fun rejectsInvalidExecutableBeforeStartingTheDriver() {
        val missing = Files.createTempDirectory("skrape-playwright-test")
        try {
            expectThrows<IllegalArgumentException> {
                val backend = PlaywrightBackend(missing.resolve("missing"))
                backend.render(BrowserRequest("http://example.test/"))
            }.message.isNotNull().contains("Chromium executable")
        } finally {
            Files.delete(missing)
        }
    }
}

@Tag("playwright-runtime")
@Execution(SAME_THREAD)
@TestInstance(PER_CLASS)
class PlaywrightBackendTest : BrowserProxyContract(PlaywrightBackend()) {
    @BeforeAll
    suspend fun renderWithTheDefaultRuntime() = withFixture { fixture ->
        val backend = PlaywrightBackend()
        expectThat(backend.capabilities().navigation)
            .isEqualTo(NavigationCapabilities(BrowserSupport.CONDITIONAL))
        val page = backend.render(BrowserRequest(fixture.url + "/page", timeout = 15.seconds))
        expectThat(page.htmlDocument { titleText }).isEqualTo("Fixture")
    }

    @Test
    suspend fun routesUnauthenticatedSocksThroughTheContext() {
        ProxyFixture().use { fixture ->
            val page = PlaywrightBackend().render(BrowserRequest(fixture.url + "/ok", timeout = 20.seconds).apply {
                proxy = fixture.socksEndpoint
            })
            expectThat(page.navigation?.status).isEqualTo(200)
            expectThat(fixture.proxyRequests.any { it.method == "SOCKS5" && it.path == "origin.test:80" }).isTrue()
        }
    }

    @Test
    suspend fun returnsMetadataAfterClick() = checkFormDestination { click("button") }

    @Test
    suspend fun returnsMetadataAfterEnter() = checkFormDestination { press(Key.Enter) }

    private suspend fun checkFormDestination(submit: BrowserActions.() -> Unit) = withFixture { fixture ->
        val snapshot = skrape(PlaywrightBackend()) {
            request {
                url = fixture.url + "/start"
                timeout = 20.seconds
                actions {
                    waitFor("#ready")
                    fill("input", "Kotlin")
                    javascript("""
                        document.querySelector('input').value += ' browser'
                    """)
                    submit()
                    waitFor("#result")
                    waitFor("iframe[data-loaded]")
                }
            }
            response { this }
        }

        val navigation = checkNotNull(snapshot.navigation)
        expectThat(snapshot.url).isEqualTo(fixture.url + "/result?q=Kotlin+browser")
        expectThat(navigation.responseUrl).isEqualTo(snapshot.url)
        expectThat(navigation.status).isEqualTo(418)
        expectThat(navigation.headers.filter { it.first.equals("X-Trace", ignoreCase = true) }.map { it.second })
            .isEqualTo(listOf("first", "second"))
        expectThat(navigation.cookiesFor(snapshot.url).map { it.name }.toSet()).isEqualTo(setOf("received", "session"))
        expectThat(snapshot.htmlDocument { findFirst("#result").text }).isEqualTo("Kotlin browser")
    }

    @Test
    suspend fun doesNotReuseOldMetadataWhenHistoryApiReturnsToAPreviousUrl() = withFixture { fixture ->
        skrape(PlaywrightBackend()) {
            request {
                url = fixture.url + "/page"
                timeout = 20.seconds
                actions {
                    click("a")
                    waitFor("#next")
                    javascript("history.pushState(null, '', '/page')")
                }
            }
            response {
                expectThat(url).isEqualTo(fixture.url + "/page")
                expectThat(htmlDocument { findFirst("#next").text }).isEqualTo("Next")
                expectThat(navigation).isNull()
            }
        }
    }

    @Test
    suspend fun isolatesCookiesAcrossParallelRequests() = withFixture { fixture ->
        val backend = PlaywrightBackend()
        suspend fun scrapeCookie(value: String): String = skrape(backend) {
            request {
                url = fixture.url + "/page"
                timeout = 20.seconds
                actions {
                    javascript("""
                        const seen = document.createElement('p')
                        seen.id = 'observed'
                        seen.textContent = document.cookie || 'empty'
                        document.body.appendChild(seen)
                        document.cookie = 'session=$value'
                    """)
                }
            }
            response { htmlDocument { findFirst("#observed").text } }
        }
        val first = async { scrapeCookie("first") }
        val second = async { scrapeCookie("second") }
        expectThat(listOf(first.await(), second.await())).isEqualTo(listOf("empty", "empty"))
        expectThat(scrapeCookie("third")).isEqualTo("empty")
    }

    @Test
    suspend fun timesOutAnUnreachableSelector() = checkActionTimeout { waitFor("#never") }

    @Test
    suspend fun timesOutJavaScriptThatDoesNotReturn() = checkActionTimeout { javascript("while (true) {}") }

    private suspend fun checkActionTimeout(action: BrowserActions.() -> Unit) = withFixture { fixture ->
        val result = runCatching {
            PlaywrightBackend().render(BrowserRequest(fixture.url + "/page", timeout = 6.seconds).apply {
                actions(action)
            })
        }
        expectThat(result).isFailure().isA<BrowserTimeout>()
        expectThat(fixture.opened.isCompleted)
            .describedAs("Chromium should reach the fixture before the action times out")
            .isTrue()
    }

    @Test
    suspend fun reapsBrowserProcessesWhenTheCallerCancels() = withFixture { fixture ->
        val existing = childProcesses().map(ProcessHandle::pid).toSet()
        val job = launch {
            PlaywrightBackend().render(BrowserRequest(fixture.url + "/page", timeout = 20.seconds).apply {
                actions { waitFor("#never") }
            })
        }
        withTimeout(15_000) { fixture.opened.await() }
        val spawned = childProcesses().filter { it.pid() !in existing }
        expectThat(spawned).describedAs("Expected an active Playwright process").isNotEmpty()
        withTimeout(7_000) {
            job.cancelAndJoin()
            while (spawned.any(ProcessHandle::isAlive)) delay(25)
        }
        expectThat(job.isCancelled).isTrue()
    }

    private fun childProcesses(): List<ProcessHandle> =
        ProcessHandle.current().descendants().use { it.toList() }
}

private suspend fun withFixture(block: suspend CoroutineScope.(Fixture) -> Unit) =
    Fixture().use { fixture -> coroutineScope { block(fixture) } }

private class Fixture : AutoCloseable {
    private val executor = Executors.newCachedThreadPool()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        executor = this@Fixture.executor
    }
    val opened = CompletableDeferred<Unit>()
    val url: String get() = "http://127.0.0.1:${server.address.port}"

    init {
        server.createContext("/start") { it.redirect("/form") }
        server.createContext("/form") {
            it.reply(200, """
                <!doctype html>
                <form action="/submit"><input name="q"><button>go</button></form>
                <script>
                    setTimeout(() => {
                        const ready = document.createElement('p')
                        ready.id = 'ready'
                        document.body.appendChild(ready)
                    }, 50)
                </script>
            """.trimIndent())
        }
        server.createContext("/submit") { it.redirect("/result?" + it.requestURI.rawQuery) }
        server.createContext("/result") {
            it.responseHeaders.add("X-Trace", "first")
            it.responseHeaders.add("X-Trace", "second")
            it.responseHeaders.add("Set-Cookie", "received=1; Path=/")
            it.responseHeaders.add("Set-Cookie", "session=abc; HttpOnly; Path=/")
            it.reply(418, """
                <!doctype html>
                <h1 id="result">Kotlin browser</h1>
                <iframe src="/subframe" onload="this.setAttribute('data-loaded', '')"></iframe>
            """.trimIndent())
        }
        server.createContext("/subframe") { it.reply(503, "<title>subframe</title>") }
        server.createContext("/page") {
            opened.complete(Unit)
            it.reply(200, """<!doctype html><title>Fixture</title><a href="/next">Continue</a>""")
        }
        server.createContext("/next") { it.reply(201, "<!doctype html><p id=next>Next</p>") }
        server.start()
    }

    override fun close() {
        server.stop(0)
        executor.shutdownNow()
    }

    private fun HttpExchange.redirect(location: String) {
        responseHeaders.set("Location", location)
        sendResponseHeaders(302, -1)
        close()
    }

    private fun HttpExchange.reply(status: Int, html: String) {
        val body = html.toByteArray()
        responseHeaders.set("Content-Type", "text/html; charset=UTF-8")
        sendResponseHeaders(status, body.size.toLong())
        responseBody.use { it.write(body) }
    }
}
