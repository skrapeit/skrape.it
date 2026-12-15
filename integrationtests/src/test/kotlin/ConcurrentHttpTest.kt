import com.sun.net.httpserver.HttpServer
import it.skrape.core.document
import it.skrape.fetcher.HttpFetcher
import it.skrape.fetcher.response
import it.skrape.fetcher.skrape
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.isEqualTo
import java.net.InetSocketAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.seconds

class ConcurrentHttpTest {
    @Test
    fun `HTTP requests overlap on a single coroutine thread`() = runBlocking {
        val requests = 2
        val arrived = CountDownLatch(requests)
        val workers = Executors.newFixedThreadPool(requests)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = workers
        server.createContext("/") { exchange ->
            // Neither request can succeed until both have reached the server.
            arrived.countDown()
            val status = if (arrived.await(10, TimeUnit.SECONDS)) 200 else 503
            val body = "<title>${exchange.requestURI.path}</title>".toByteArray()
            exchange.responseHeaders.add("Content-Type", "text/html")
            exchange.sendResponseHeaders(status, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            coroutineScope {
                repeat(requests) { index ->
                    launch { checkPage(server.address.port, "/$index") }
                }
            }
        } finally {
            server.stop(0)
            workers.shutdownNow()
        }
    }

    private suspend fun checkPage(port: Int, path: String) {
        skrape(HttpFetcher) {
            request {
                url = "http://127.0.0.1:$port$path"
                timeout = 30.seconds
            }
            response {
                expectThat(responseStatus.code).isEqualTo(200)
                expectThat(responseStatus.message).isEqualTo("OK")
                expectThat(document.findFirst("title").text).isEqualTo(path)
            }
        }
    }
}
