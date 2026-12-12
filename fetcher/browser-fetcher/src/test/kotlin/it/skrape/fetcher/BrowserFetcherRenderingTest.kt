package it.skrape.fetcher

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.contains
import strikt.assertions.isEqualTo
import java.net.InetSocketAddress

class BrowserFetcherRenderingTest {
    private val pageWithDelayedScript = """
        <html>
            <head><title>Before</title></head>
            <body>
                <script>
                    setTimeout(() => { document.title = "After"; }, 100);
                </script>
            </body>
        </html>
    """.trimIndent()

    @Test
    fun `waits for delayed JavaScript in inline HTML`() {
        expectThat(BrowserFetcher.render(pageWithDelayedScript)).contains("<title>After</title>")
    }

    @Test
    fun `waits for delayed JavaScript after navigating and retains response metadata`() = runBlocking<Unit> {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/page") { exchange ->
            val body = pageWithDelayedScript.toByteArray()
            exchange.responseHeaders.add("Content-Type", "text/html; charset=UTF-8")
            exchange.responseHeaders.add("X-Trace", "first")
            exchange.responseHeaders.add("X-Trace", "second")
            exchange.sendResponseHeaders(418, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val url = "http://127.0.0.1:${server.address.port}/page"
            val result = BrowserFetcher.fetch(Request(url = url))

            expectThat(result.responseBody).contains("<title>After</title>")
            expectThat(result.responseStatus.code).isEqualTo(418)
            expectThat(result.baseUri).isEqualTo(url)
            expectThat(result.httpHeaderValues("x-trace")).isEqualTo(listOf("first", "second"))
        } finally {
            server.stop(0)
        }
    }
}
