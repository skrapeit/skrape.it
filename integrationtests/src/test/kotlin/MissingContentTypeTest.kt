import com.sun.net.httpserver.HttpServer
import it.skrape.fetcher.response
import it.skrape.fetcher.skrape
import it.skrape.matchers.ContentTypes
import it.skrape.matchers.toBe
import org.junit.jupiter.api.Test
import strikt.api.expectThrows
import strikt.assertions.contains
import strikt.assertions.isNotNull
import strikt.assertions.message
import java.net.InetSocketAddress

class MissingContentTypeTest {
    @Test
    fun `missing content type on a real HTTP response is an assertion failure`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            exchange.sendResponseHeaders(204, -1)
            exchange.close()
        }
        server.start()
        try {
            expectThrows<AssertionError> {
                skrape {
                    request { url = "http://127.0.0.1:${server.address.port}/" }
                    response { contentType toBe ContentTypes.TEXT_HTML }
                }
            }.message.isNotNull().contains("Content-Type").contains("text/html")
        } finally {
            server.stop(0)
        }
    }
}
