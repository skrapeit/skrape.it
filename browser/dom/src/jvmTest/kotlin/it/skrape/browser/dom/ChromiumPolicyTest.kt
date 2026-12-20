package it.skrape.browser.dom

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import it.skrape.browser.BrowserRequest
import it.skrape.browser.playwright.PlaywrightBackend
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.contains
import java.net.InetSocketAddress
import kotlin.time.Duration.Companion.seconds

/**
 * Two real loopback origins. Intercepting the responses with Playwright's route.fulfill
 * would synthesize missing CORS grants and invalidate the reference result.
 */
@Tag("dom-runtime")
@Tag("playwright-runtime")
internal class ChromiumPolicyTest {
    @Test
    fun compareEmbeddingReadingAndExecutionWithChromium() = runBlocking<Unit> {
        val page = server()
        val remote = server()
        try {
            val cdn = remote.origin
            fixtures(page, remote, cdn)
            val request = BrowserRequest(page.origin + "/", timeout = 20.seconds).apply { actions { waitFor("#done") } }
            for (engine in listOf(PlaywrightBackend(), domBrowser(ResourcePolicy.BROWSER))) {
                val html = engine.render(request).html
                expectThat(html).contains("""<b id="classic">classic</b><b id="module">module</b><b id="denied"></b>""")
                val values = "data,blocked,opaque:0,blocked,blocked,data,blocked"
                expectThat(html).contains("""<output id="done">$values</output>""")
            }
        } finally {
            page.stop(0)
            remote.stop(0)
        }
    }

    private fun fixtures(page: HttpServer, remote: HttpServer, cdn: String) {
        remote.createContext("/") { exchange ->
            val path = exchange.requestURI.path
            val origin = exchange.requestHeaders.getFirst("Origin")
            if (path == "/allow" && origin == page.origin) {
                exchange.responseHeaders.add("Access-Control-Allow-Origin", origin)
            }
            if (path == "/module.js") exchange.responseHeaders.add("Access-Control-Allow-Origin", "*")
            val content = when (path) {
                "/app.js" -> "document.querySelector('#classic').textContent='classic'"
                "/module.js" -> "document.querySelector('#module').textContent='module'"
                "/deny.js" -> "document.querySelector('#denied').textContent='unexpected'"
                else -> "data"
            }
            exchange.send(if (path.endsWith(".js")) "text/javascript" else "text/plain", content)
        }
        page.createContext("/") { exchange ->
            exchange.responseHeaders.add(
                "Content-Security-Policy",
                "script-src 'nonce-abc' $cdn; connect-src $cdn; default-src 'none'",
            )
            exchange.send("text/html", """
                <!doctype html><head><meta http-equiv="Content-Security-Policy" content="connect-src $cdn"></head>
                <body><b id="classic"></b><b id="module"></b><b id="denied"></b><output></output>
                <script>document.querySelector('#denied').textContent='unexpected'</script>
                <script src="$cdn/app.js"></script>
                <script type="module" src="$cdn/module.js"></script>
                <script type="module" src="$cdn/deny.js"></script>
                <script nonce="abc">
                  async function read(url, mode) {
                    try {
                      const r = await fetch(url, {mode})
                      return r.type === 'opaque' ? 'opaque:' + r.status + await r.text() : await r.text()
                    } catch { return 'blocked' }
                  }
                  const xhr = path => new Promise(resolve => {
                    const x = new XMLHttpRequest()
                    x.open('GET', '$cdn/' + path)
                    x.onload = () => resolve(x.responseText)
                    x.onerror = () => resolve('blocked')
                    x.send()
                  })
                  Promise.all([read('$cdn/allow'), read('$cdn/deny'), read('$cdn/deny', 'no-cors'),
                    read('$cdn/allow', 'same-origin'), read('/local'), xhr('allow'), xhr('deny')])
                    .then(values => {
                      const result = document.querySelector('output')
                      result.textContent = values.join(',')
                      result.id = 'done'
                    })
                </script>
            """.trimIndent())
        }
    }

    private fun server() = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply { start() }

    private val HttpServer.origin: String get() = "http://127.0.0.1:${address.port}"

    private fun HttpExchange.send(type: String, data: String) {
        responseHeaders.add("Content-Type", type)
        val bytes = data.encodeToByteArray()
        sendResponseHeaders(200, bytes.size.toLong())
        responseBody.use { it.write(bytes) }
    }
}
