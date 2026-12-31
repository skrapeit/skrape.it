package it.skrape.browser.dom

import com.sun.net.httpserver.HttpServer
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.htmlDocument
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.time.Duration.Companion.seconds
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.isEqualTo
import strikt.assertions.isTrue
import strikt.assertions.message

@Tag("dom-runtime")
internal class DomReplayWorkerTest {
    @Test
    suspend fun replaysAStoppedShopTwiceWithFreshStorageAndNoNetwork() {
        val shop = ReplayShop()
        val request = BrowserRequest(shop.origin + "/start", timeout = 10.seconds).apply {
            actions { waitFor("#ready") }
        }
        val expected = listOf("/start", "/offer", "/offer.js", "/price", "/price")
        val recording = shop.use {
            domBrowser(allowUrl = { url -> url.startsWith(shop.origin + "/") }).record(request, "shop") { hop ->
                shop.matches(hop)
            }
        }
        expectThat(shop.paths.toList()).isEqualTo(expected)
        expectThat(recording.complete).isTrue()
        expectThat(recording.entries.map { it.url }).isEqualTo(expected.map { path -> shop.origin + path })

        val checks = mutableListOf<String>()
        val offline = DomBackend(
            renderer = BundledRenderer(),
            fetch = { error("Live transport after shutdown") },
            allowUrl = { url -> checks.add(url) },
        )
        repeat(2) {
            checks.clear()
            val result = offline.replay(request, recording)
            expectThat(result.url).isEqualTo(shop.origin + "/offer")
            // Same identity and price rule as cli/contracts/v1/examples/offer.json.
            val row = result.htmlDocument { findSingle("main[data-offer]") }
            val amount = row.findSingle(".now")
            expectThat(row.attribute("data-offer")).isEqualTo("NX1-256-BK")
            expectThat(amount.attribute("data-before")).isEqualTo("48900")
            expectThat(amount.attribute("data-eur-cents")).isEqualTo("49900")
            expectThat(checks.toList()).isEqualTo(expected.map { path -> shop.origin + path })
        }

        val denied = domBrowser(allowUrl = { !it.endsWith("/offer.js") })
        expectThrows<BrowserFailure> { denied.replay(request, recording) }
            .message.isEqualTo("DOM replay hop 3: resource denied")
    }
}

private class ReplayShop : AutoCloseable {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    val origin = "http://127.0.0.1:${server.address.port}"
    val paths = CopyOnWriteArrayList<String>()
    private val html = """
        <aside><span class="now" data-eur-cents="999">Accessory</span></aside>
        <main data-offer="NX1-256-BK"><span class="now"></span></main>
        <script type="module" src="/offer.js"></script>
    """.trimIndent()
    private val module = """
        async function readPrice() {
          return (await (await fetch('/price')).json()).cents
        }
        async function show() {
          if (localStorage.getItem('visited')) return
          localStorage.setItem('visited', 'yes')
          const before = await readPrice()
          const after = await readPrice()
          setTimeout(() => {
            const row = document.querySelector('main .now')
            row.setAttribute('data-before', String(before))
            row.setAttribute('data-eur-cents', String(after))
            row.id = 'ready'
          }, 25)
        }
        show()
    """.trimIndent()
    private val prices = listOf("""{"cents":48900}""", """{"cents":49900}""")

    init {
        server.createContext("/") { exchange ->
            val path = exchange.requestURI.path
            paths.add(path)
            val (type, body) = when (path) {
                "/start" -> {
                    exchange.responseHeaders.add("Location", "/offer")
                    "text/html" to ""
                }
                "/offer" -> "text/html" to html
                "/offer.js" -> "text/javascript" to module
                "/price" -> "application/json" to prices[paths.count { it == path } - 1]
                else -> error("Unexpected path")
            }
            exchange.responseHeaders.add("Content-Type", type)
            val bytes = body.encodeToByteArray()
            exchange.sendResponseHeaders(if (path == "/start") 302 else 200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
    }

    fun matches(hop: DomRecordedHop): Boolean {
        val path = hop.url?.removePrefix(origin)
        val body = hop.body?.decodeToString()
        val type = when (path) {
            "/start", "/offer" -> "text/html"
            "/offer.js" -> "text/javascript"
            "/price" -> "application/json"
            else -> return false
        }
        val redirect = path == "/start"
        val headers = buildMap {
            put("content-type", listOf(type))
            if (redirect) put("location", listOf("/offer"))
        }
        val expectedBody = when (path) {
            "/start" -> body == ""
            "/offer" -> body == html
            "/offer.js" -> body == module
            else -> body in prices
        }
        return hop.status == (if (redirect) 302 else 200) && hop.headers == headers &&
            hop.contentType == type && expectedBody
    }

    override fun close() = server.stop(0)
}
