package it.skrape.test

import com.sun.net.httpserver.HttpServer
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSupport
import it.skrape.browser.Key
import it.skrape.browser.NavigationCapabilities
import it.skrape.browser.asFetcher
import it.skrape.browser.htmlDocument
import it.skrape.browser.skrapeBlocking
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.contains
import strikt.assertions.isA
import strikt.assertions.isNotNull
import strikt.assertions.isSameInstanceAs
import strikt.assertions.isEqualTo
import strikt.assertions.isNull
import java.net.InetSocketAddress
import kotlin.time.Duration.Companion.seconds

private val SCRIPT_TEST_TIMEOUT = 15.seconds
private const val DELAYED_PAGE = """
    <html><head><title>Before</title></head><body>
    <script>setTimeout(() => { document.title = "After"; }, 100);</script>
    </body></html>
"""

public abstract class BrowserActionsContract(private val factory: LocalBrowserFactory) {
    @Test
    public fun `waits for delayed JavaScript in inline HTML`() {
        expectThat(factory().renderHtml(DELAYED_PAGE)).contains("<title>After</title>")
    }

    @Test
    public fun `waits for delayed JavaScript without actions and preserves navigation metadata`(): Unit =
        withPage(html = DELAYED_PAGE, status = 418) { url ->
            val result = runBlocking {
                factory().asFetcher().fetch(BrowserRequest(url, timeout = SCRIPT_TEST_TIMEOUT))
            }

            expectThat(result.body).contains("<title>After</title>")
            expectThat(result.status.code).isEqualTo(418)
            expectThat(result.baseUri).isEqualTo(url)
            expectThat(result.headerValues("x-trace")).isEqualTo(listOf("first", "second"))
        }

    @Test
    public fun `history changes do not inherit stale HTTP details`(): Unit = withPage { url ->
        val backend = factory()
        expectThat(backend.capabilities().navigation)
            .isEqualTo(NavigationCapabilities(BrowserSupport.CONDITIONAL))
        val snapshot = skrapeBlocking(backend) {
            request {
                this.url = url
                timeout = SCRIPT_TEST_TIMEOUT
                actions { javascript("history.pushState({}, '', '/local-route')") }
            }
            response { this }
        }
        expectThat(snapshot.url).isEqualTo("${url}local-route")
        expectThat(snapshot.navigation).isNull()
    }

    @Test
    public fun `fills a field and submits the form with Enter`(): Unit = withPage(
        html = """<html><body><form action="/submitted"><input id="query" name="q"></form></body></html>""",
    ) { url ->
        val snapshot = skrapeBlocking(factory()) {
            request {
                this.url = url
                timeout = SCRIPT_TEST_TIMEOUT
                actions {
                    fill("#query", "Kotlin")
                    press(Key.Enter)
                }
            }
            response { this }
        }

        expectThat(snapshot.url).isEqualTo("${url}submitted?q=Kotlin")
    }

    @Test
    public fun `blocking scrape executes multiline JavaScript between browser actions`(): Unit = withPage { url ->
        val text = skrapeBlocking(factory()) {
            request {
                this.url = url
                timeout = SCRIPT_TEST_TIMEOUT
                actions {
                    fill("#query", "Kotlin")
                    javascript("""
                        const output = document.createElement('p');
                        output.id = 'result';
                        output.textContent = document.querySelector('#query').value + ' "DSL"';
                        document.body.appendChild(output);
                    """)
                    waitFor("#result")
                }
            }
            response { htmlDocument { findFirst("#result").text } }
        }

        expectThat(text).isEqualTo("Kotlin \"DSL\"")
    }

    @Test
    public fun `reports explicit script failures`(): Unit = withPage { url ->
        val error = runCatching {
            skrapeBlocking(factory()) {
                request {
                    this.url = url
                    timeout = SCRIPT_TEST_TIMEOUT
                    actions { javascript("throw new Error('test script failed')") }
                }
                response { html }
            }
        }.exceptionOrNull()

        expectThat(error).isA<BrowserFailure>()
        expectThat(error?.cause).isNotNull()
        expectThat(error?.message.orEmpty()).contains("test script failed")
    }

    @Test
    public fun `preserves exceptions from caller configuration`() {
        val original = java.io.IOException("user callback")
        val backend = factory { throw original }
        val error = runCatching { runBlocking { backend.render(BrowserRequest("https://example.test/")) } }
        expectThat(error.exceptionOrNull()).isSameInstanceAs(original)
    }

    @Test
    public fun `reports all non-text targets as browser failures`(): Unit =
        withPage(html = """<input type="checkbox"><button>Submit</button>""") { url ->
            for (selector in listOf("input", "button")) {
                val request = BrowserRequest(url, timeout = SCRIPT_TEST_TIMEOUT).apply {
                    actions { fill(selector, "value") }
                }
                expectThrows<BrowserFailure> { factory().render(request) }
            }
        }

    private fun withPage(
        html: String = "<!doctype html><html><body><input id='query'></body></html>",
        status: Int = 200,
        test: (String) -> Unit,
    ) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val body = html.toByteArray()
            exchange.responseHeaders.set("Content-Type", "text/html; charset=UTF-8")
            exchange.responseHeaders.add("X-Trace", "first")
            exchange.responseHeaders.add("X-Trace", "second")
            exchange.sendResponseHeaders(status, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            test("http://127.0.0.1:${server.address.port}/")
        } finally {
            server.stop(0)
        }
    }
}
