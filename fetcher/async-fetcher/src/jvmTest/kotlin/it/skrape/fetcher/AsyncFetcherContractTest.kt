package it.skrape.fetcher

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import strikt.api.expectThat
import strikt.assertions.isEqualTo
import java.net.InetSocketAddress

class AsyncFetcherContractTest {
    @ParameterizedTest
    @ValueSource(ints = [200, 503])
    fun `reads a complete streamed UTF-8 response`(status: Int) = runBlocking<Unit> {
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
            val result = AsyncFetcher.fetch(Request(url = "http://127.0.0.1:${server.address.port}/"))
            expectThat(result.responseStatus.code).isEqualTo(status)
            expectThat(result.responseBody).isEqualTo(chunk.repeat(32))
            expectThat(result.contentType).isEqualTo("text/html;charset=UTF-8")
            expectThat(result.headers.entries.single { it.key.equals("X-Trace", true) }.value)
                .isEqualTo("first")
            expectThat(result.cookies.single().sameSite).isEqualTo(SameSite.STRICT)
            expectThat(result.cookies.single().value).isEqualTo("example=")
        } finally {
            server.stop(0)
        }
    }
}
