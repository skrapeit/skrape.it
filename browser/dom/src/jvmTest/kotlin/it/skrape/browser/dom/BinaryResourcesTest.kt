package it.skrape.browser.dom

import com.sun.net.httpserver.HttpServer
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.fetcher.SkrapeResponse
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.contains
import strikt.assertions.isEmpty
import strikt.assertions.isEqualTo
import java.net.InetSocketAddress
import kotlin.io.encoding.Base64
import kotlin.time.Duration.Companion.seconds

@Tag("dom-runtime")
internal class BinaryResourcesTest {
    private val site = LocalPage()

    @Test
    fun encodesOnlyCompleteCharactersIntoTheSpecifiedView() = runBlocking<Unit> {
        val page = site.visit(
            """
            <script>
              const bytes = new Uint8Array(6).fill(42)
              const view = bytes.subarray(1, 5)
              const encoder = new TextEncoder()
              const first = encoder.encodeInto('a🦊', view)
              const prefix = bytes.join(',')
              const second = encoder.encodeInto('🦊', view)
              document.title = [first.read, first.written, prefix,
                second.read, second.written, bytes.join(',')].join('/')
            </script>
            """.trimIndent(),
        )
        expectThat(page.html).contains("<title>1/1/42,97,42,42,42,42/2/4/42,240,159,166,138,42</title>")
    }

    @Test
    fun servesBinaryFetchAndXhrWithoutTranscodingOrRefetchingClones() = runBlocking<Unit> {
        // add(i32, i32) with a custom section containing non-UTF-8 bytes.
        val module = Base64.decode("AGFzbQEAAAABBwFgAn9/AX8DAgEABwcBA2FkZAAACgkBBwAgACABags=") +
            byteArrayOf(0, 4, 1, 120, -1, -128)
        val html = """
            <script>
              const xhr = new XMLHttpRequest()
              xhr.open('GET', '/bytes')
              xhr.responseType = 'arraybuffer'
              xhr.onload = async () => {
                const response = await fetch('/module')
                const copy = response.clone()
                const compiled = await WebAssembly.compileStreaming(response.clone())
                const { instance } = await WebAssembly.instantiateStreaming(Promise.resolve(response))
                const raw = new Uint8Array(await copy.arrayBuffer())
                const type = copy.headers.get('Content-Type')
                const error = await WebAssembly.instantiateStreaming(fetch('/bytes')).then(
                  () => 'accepted', e => e.name
                )
                document.title = [compiled instanceof WebAssembly.Module, instance.exports.add(20, 22),
                  type, raw.slice(-2).join(','), new Uint8Array(xhr.response).join(','), error].join('|')
              }
              xhr.send()
            </script>
        """.trimIndent()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            server.serve("/", "text/html", html.encodeToByteArray())
            server.serve("/module", "application/wasm", module)
            server.serve("/bytes", "application/octet-stream", byteArrayOf(0, -1, -128, 42))
            server.start()
            // The first HTTP client and native worker can both start cold on a shared runner.
            val request = BrowserRequest("http://127.0.0.1:${server.address.port}/", timeout = 15.seconds)
            val trace = domBrowser().renderWithTrace(request)
            expectThat(trace.scriptErrors).isEmpty()
            expectThat(trace.snapshot.html)
                .contains("<title>true|42|application/wasm|255,128|0,255,128,42|TypeError</title>")
            expectThat(trace.responses.size).isEqualTo(4)
            val wasm = trace.responses.single { it.url.endsWith("/module") }
            wasm.binaryBody?.fill(0)
            expectThat(wasm.binaryBody?.toList()).isEqualTo(module.toList())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun chargesRawByteLengthAndKeepsBlobAndArrayBufferIndependent() = runBlocking<Unit> {
        val url = "https://bytes.test/"
        val page = response(
            """
            <script>
              fetch('/data').then(async response => {
                const blob = await response.clone().blob()
                const bytes = new Uint8Array(await response.arrayBuffer())
                bytes.fill(0)
                const copy = new Uint8Array(await blob.arrayBuffer())
                document.title = [response.url, response.redirected, response.status,
                  blob.type, blob.size, bytes.length, copy[128], copy[copy.length - 1]].join('|')
              })
            </script>
            """.trimIndent(),
        )
        suspend fun load(size: Int) = DomBackend(BundledRenderer(), { request ->
            when (request.url) {
                url -> page
                "${url}data" -> response("", 307, "Location" to "/payload")
                "${url}payload" -> SkrapeResponse.binary(
                    binaryBody = ByteArray(size) { it.toByte() },
                    status = SkrapeResponse.Status(200, "OK"),
                    contentType = "application/octet-stream",
                    headers = emptyMap(),
                    cookies = emptyList(),
                )
                else -> error("Unexpected URL")
            }
        }).render(BrowserRequest(url))

        val limit = 4 * 1024 * 1024
        expectThat(load(limit).html)
            .contains("<title>${url}payload|true|200|application/octet-stream|$limit|$limit|128|255</title>")
        expectThrows<BrowserFailure> { load(limit + 1) }
    }

    private fun HttpServer.serve(path: String, type: String, bytes: ByteArray) {
        createContext(path) { exchange ->
            exchange.responseHeaders.set("Content-Type", type)
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
    }
}
