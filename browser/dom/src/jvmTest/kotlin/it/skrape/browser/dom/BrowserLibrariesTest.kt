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
import java.io.File
import java.net.InetSocketAddress
import kotlin.io.encoding.Base64

@Tag("dom-runtime")
internal class BrowserLibrariesTest {
    private val site = LocalPage()

    @Test
    fun chartJsDrawsAndUpdatesThreeBars() = runBlocking<Unit> {
        val page = site.visit(
            """
            <div><canvas width="300" height="150"></canvas></div>
            <script src="/chart.js"></script>
            <script>
              const canvas = document.querySelector('canvas')
              const ticks = { display: false, autoSkip: false }
              const chart = new Chart(canvas, {
                type: 'bar',
                data: {
                  labels: ['a', 'b', 'c'],
                  datasets: [{ data: [2, 4, 8], backgroundColor: '#3467ab' }]
                },
                options: {
                  responsive: false, animation: false, plugins: { legend: { display: false } },
                  scales: {
                    x: { display: false, ticks },
                    y: { display: false, min: 0, max: 10, ticks: { ...ticks, callback: String } }
                  }
                }
              })
              const sample = () => canvas.getContext('2d').getImageData(150, 110, 1, 1).data
              const before = sample().join(',')
              chart.data.datasets[0].data[1] = 1
              chart.update('none')
              document.title = [Chart.version, chart.getDatasetMeta(0).data.length, before, sample()[3]].join('/')
              chart.destroy()
            </script>
            """.trimIndent(),
            "/chart.js" to script("chartJs.script"),
        )
        expectThat(page.html).contains("<title>4.5.1/3/52,103,171,255/0</title>")
    }

    @Test
    fun xxHashWasmHashesAsciiAndUnicodeInModuleMemory() = runBlocking<Unit> {
        val page = site.visit(
            """
            <script src="/hash.js"></script>
            <script>
              xxhash().then(h => document.title = [h.h32ToString('skrape{it}'), h.h64ToString('🦊')].join('/'))
            </script>
            """.trimIndent(),
            "/hash.js" to script("xxHash.script"),
        )
        expectThat(page.html).contains("<title>1c7c8ee8/5f713c7f79c3ecf6</title>")
    }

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
    fun transformsRectanglesAndRestoresThePreviousClip() = runBlocking<Unit> {
        val page = site.visit(
            """
            <canvas width="5" height="1"></canvas>
            <script>
              const ctx = document.querySelector('canvas').getContext('2d')
              ctx.save()
              ctx.setTransform(2, 0, 0, 1, 1, 0)
              ctx.beginPath()
              ctx.rect(0, 0, 1, 1)
              ctx.clip()
              ctx.resetTransform()
              ctx.fillRect(0, 0, 5, 1)
              ctx.restore()
              ctx.fillRect(4, 0, 1, 1)
              const data = ctx.getImageData(0, 0, 5, 1).data
              document.title = data.filter((_, i) => i % 4 === 3).join(',')
            </script>
            """.trimIndent(),
        )
        expectThat(page.html).contains("<title>0,255,255,0,255</title>")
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
            val request = BrowserRequest("http://127.0.0.1:${server.address.port}/")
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
                document.title = [blob.type, blob.size, bytes.length, copy[128], copy[copy.length - 1]].join('|')
              })
            </script>
            """.trimIndent(),
        )
        suspend fun load(size: Int) = DomBackend(BundledRenderer(), { request ->
            when (request.url) {
                url -> page
                "${url}data" -> SkrapeResponse(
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
        expectThat(load(limit).html).contains("<title>application/octet-stream|$limit|$limit|128|255</title>")
        expectThrows<BrowserFailure> { load(limit + 1) }
    }

    private fun script(property: String) = File(checkNotNull(System.getProperty(property))).readText()

    private fun HttpServer.serve(path: String, type: String, bytes: ByteArray) {
        createContext(path) { exchange ->
            exchange.responseHeaders.set("Content-Type", type)
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
    }
}
