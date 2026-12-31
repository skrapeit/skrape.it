package it.skrape.fetcher

import WireMockFixture
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.anyUrl
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.ok
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.sun.net.httpserver.HttpServer
import io.ktor.client.HttpClient
import org.junit.jupiter.api.AutoClose
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.NullSource
import org.junit.jupiter.params.provider.ValueSource
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.cause
import strikt.assertions.isA
import java.io.IOException
import strikt.assertions.isEqualTo
import strikt.assertions.isNull
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger

class HttpFetcherContractTest {
    @AutoClose
    private val site = WireMockFixture()

    @Test
    fun `preserves the cause of an aborted HTTP response`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange -> exchange.close() }
        server.start()
        try {
            expectThrows<FetchException> {
                HttpFetcher.fetch(Request(url = "http://127.0.0.1:${server.address.port}/"))
            }.cause.isA<IOException>()
        } finally {
            server.stop(0)
        }
    }

    @Test
    suspend fun `a dropped connection after receiving a POST must not replay the mutation`() {
        val attempts = AtomicInteger()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            exchange.requestBody.readAllBytes()
            attempts.incrementAndGet()
            exchange.close()
        }
        server.start()
        try {
            skrape {
                request {
                    url = "http://127.0.0.1:${server.address.port}/"
                    method = Method.POST
                    body = "data"
                }
                expectThrows<FetchException> { response { body } }
                expectThrows<FetchException> { response { status.code } }
            }
            expectThat(attempts.get()).isEqualTo(1)
        } finally {
            server.stop(0)
        }
    }

    @Test
    suspend fun `the bounded reader checks bytes before decoding even without a length header`() {
        val bytes = "Grüße".toByteArray(Charsets.ISO_8859_1)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            exchange.responseHeaders.add("Content-Type", "text/plain; charset=ISO-8859-1")
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        val client = HttpClient()
        try {
            val request = Request(url = "http://127.0.0.1:${server.address.port}/")
            val limit = bytes.size.toLong()
            expectThrows<IOException> { client.readResponse(request, limit - 1) }
            expectThat(client.readResponse(request, limit).body).isEqualTo("Grüße")
        } finally {
            client.close()
            server.stop(0)
        }
    }

    @Test
    suspend fun `a 503 with an immediate retry hint must not replay even an empty POST`() {
        site.client.register(post("/").willReturn(aResponse().withStatus(503).withHeader("Retry-After", "0")))
        val response = HttpFetcher.fetch(Request(url = site.httpUrl, method = Method.POST))
        expectThat(response.status.code).isEqualTo(503)
        site.client.verifyThat(1, anyRequestedFor(anyUrl()))
    }

    @Test
    suspend fun `reading status and body submits the POST only once`() {
        site.client.register(post("/").willReturn(aResponse().withStatus(201).withBody("POST-1")))
        skrape {
            request {
                url = site.httpUrl
                method = Method.POST
            }
            expectThat(response { status.code }).isEqualTo(201)
            expectThat(response { body }).isEqualTo("POST-1")
        }
        site.client.verifyThat(1, anyRequestedFor(anyUrl()))
    }

    @Test
    suspend fun `sends a single custom content type and decodes the response independently`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val html = """<a data-item href="/דלי-ריי/">שלום</a>"""
        server.createContext("/") { exchange ->
            exchange.responseHeaders.add("X-Types", exchange.requestHeaders["Content-Type"].orEmpty().joinToString())
            exchange.responseHeaders.add("X-Trace", exchange.requestHeaders["X-Trace"].orEmpty().joinToString())
            exchange.responseHeaders.add("Content-Type", "text/html; charset=UTF-8")
            val bytes = html.toByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val result = skrape {
                request {
                    url = "http://127.0.0.1:${server.address.port}/"
                    method = Method.POST
                    headers = mapOf("X-Trace" to "first")
                    headers {
                        "x-trace" to "second"
                        "content-type" to "text/plain"
                    }
                    body {
                        contentType = "text/html;charset=ISO-8859-1"
                        data = "Grüße"
                    }
                }
                response { this }
            }
            expectThat(result.header("X-Trace")).isEqualTo("second")
            expectThat(result.header("X-Types")?.replace(" ", "")).isEqualTo("text/html;charset=ISO-8859-1")
            expectThat(result.body).isEqualTo(html)
        } finally {
            server.stop(0)
        }
    }

    @Test
    suspend fun `sends request cookies and decodes the response charset`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val cookie = exchange.requestHeaders.getFirst("Cookie")
            val bytes = "Grüße: $cookie".toByteArray(Charsets.ISO_8859_1)
            exchange.responseHeaders.add("Content-Type", "text/plain; charset=ISO-8859-1")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val request = Request(
                url = "http://127.0.0.1:${server.address.port}/",
                cookies = mapOf("session" to "example"),
            )
            expectThat(HttpFetcher.fetch(request).body).isEqualTo("Grüße: session=example")
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `blocking scrape uses Ktor by default`() {
        val html = "<title>Blocking HTTP</title>"
        site.client.register(get("/").willReturn(ok(html).withHeader("Content-Type", "text/html; charset=UTF-8")))
        val result = skrapeBlocking {
            request { url = site.httpUrl }
            response { body }
        }
        expectThat(result).isEqualTo(html)
    }

    @Test
    suspend fun `preserves quoted content type values and compacts only parameter separators`() {
        val type = "text/plain; name=\"two words; v2.txt\"; charset=UTF-8"
        site.client.register(get("/").willReturn(ok("Grüße").withHeader("Content-Type", type)))
        val result = HttpFetcher.fetch(Request(url = site.httpUrl))

        expectThat(result.contentType).isEqualTo("text/plain;name=\"two words; v2.txt\";charset=UTF-8")
        expectThat(result.header("Content-Type")).isEqualTo(type)
        expectThat(result.body).isEqualTo("Grüße")
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = ["", "bogus"])
    suspend fun `reads UTF-8 text when the content type is missing or invalid`(header: String?) {
        val response = ok("Grüße")
        if (header != null) response.withHeader("Content-Type", header)
        site.client.register(get("/").willReturn(response))
        val result = HttpFetcher.fetch(Request(url = site.httpUrl))

        expectThat(result.contentType).isNull()
        expectThat(result.header("Content-Type")).isEqualTo(header)
        expectThat(result.body).isEqualTo("Grüße")
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "application/wasm",
            "application/wasm; name=\"two words.wasm\"",
            "Application/Octet-Stream; name=file.bin",
        ],
    )
    suspend fun `preserves binary responses independently of the file extension`(type: String) {
        val bytes = byteArrayOf(0, -1, -128, 42)
        site.client.register(get("/").willReturn(ok().withHeader("Content-Type", type).withBody(bytes)))
        val result = HttpFetcher.fetch(Request(url = site.httpUrl))
        expectThat(result.binaryBody?.toList()).isEqualTo(bytes.toList())
        expectThat(result.body).isEqualTo(bytes.decodeToString())
    }

    @ParameterizedTest
    @ValueSource(ints = [200, 503])
    suspend fun `reads a complete streamed UTF-8 response`(status: Int) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val chunk = "<p>Grüße aus dem Stream</p>".repeat(1024)
        server.createContext("/") { exchange ->
            exchange.responseHeaders.add("Content-Type", "text/html; charset=UTF-8")
            exchange.responseHeaders.add("X-Trace", "first")
            exchange.responseHeaders.add("X-Trace", "second")
            exchange.responseHeaders.add("Set-Cookie", "session=example=; SameSite=Strict")
            exchange.responseHeaders.add("Set-Cookie", "malformed")
            exchange.sendResponseHeaders(status, 0)
            exchange.responseBody.bufferedWriter(Charsets.UTF_8).use { writer ->
                repeat(32) {
                    writer.write(chunk)
                    writer.flush()
                }
            }
        }
        server.start()
        try {
            val result = skrape {
                request { url = "http://127.0.0.1:${server.address.port}/" }
                response { this }
            }
            expectThat(result.status.code).isEqualTo(status)
            expectThat(result.body).isEqualTo(chunk.repeat(32))
            expectThat(result.binaryBody).isEqualTo(null)
            expectThat(result.contentType).isEqualTo("text/html;charset=UTF-8")
            expectThat(result.headerValues("x-trace")).isEqualTo(listOf("first", "second"))
            expectThat(result.headerValues("SET-cookie"))
                .isEqualTo(listOf("session=example=; SameSite=Strict", "malformed"))
            expectThat(result.cookies.single().sameSite).isEqualTo(SameSite.STRICT)
            expectThat(result.cookies.single().value).isEqualTo("example=")
        } finally {
            server.stop(0)
        }
    }
}
