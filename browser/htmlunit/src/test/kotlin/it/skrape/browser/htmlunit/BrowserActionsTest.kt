package it.skrape.browser.htmlunit

import com.sun.net.httpserver.HttpServer
import it.skrape.browser.htmlDocument
import it.skrape.browser.skrapeBlocking
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.contains
import strikt.assertions.isEqualTo
import java.net.InetSocketAddress

private const val SCRIPT_TEST_TIMEOUT_MILLIS = 15_000

class BrowserActionsTest {
    @Test
    fun `blocking scrape executes multiline JavaScript between browser actions`() = withPage { url ->
        val text = skrapeBlocking(HtmlUnitBackend()) {
            request {
                this.url = url
                timeoutMillis = SCRIPT_TEST_TIMEOUT_MILLIS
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
    fun `reports explicit script failures`() = withPage { url ->
        val error = runCatching {
            skrapeBlocking(HtmlUnitBackend()) {
                request {
                    this.url = url
                    timeoutMillis = SCRIPT_TEST_TIMEOUT_MILLIS
                    actions { javascript("throw new Error('test script failed')") }
                }
                response { html }
            }
        }.exceptionOrNull()

        expectThat(error?.message.orEmpty()).contains("test script failed")
    }

    private fun withPage(test: (String) -> Unit) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val html = "<!doctype html><html><body><input id='query'></body></html>".toByteArray()
            exchange.responseHeaders.set("Content-Type", "text/html; charset=UTF-8")
            exchange.sendResponseHeaders(200, html.size.toLong())
            exchange.responseBody.use { it.write(html) }
        }
        server.start()
        try {
            test("http://127.0.0.1:${server.address.port}/")
        } finally {
            server.stop(0)
        }
    }
}
