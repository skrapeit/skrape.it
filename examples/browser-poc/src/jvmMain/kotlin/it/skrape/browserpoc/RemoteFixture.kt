package it.skrape.browserpoc

import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserTimeout
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

internal fun serveRemoteFixture(backend: BrowserBackend) {
    Fixtures(port = 38716).use { fixtures ->
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 38717), 0)
        val urls = setOf(fixtures.baseUrl + "/start", fixtures.baseUrl + "/static")
        server.createContext("/render") { exchange ->
            val (status, body) = try {
                require(exchange.requestMethod == "POST")
                val payload = exchange.requestBody.readNBytes(16_385)
                require(payload.size <= 16_384)
                val request = Json.parseToJsonElement(payload.decodeToString()).jsonObject.decodeRequest()
                require(request.url in urls && request.timeoutMillis in 1..15_000)
                200 to runBlocking { backend.render(request).encode().toString() }
            } catch (_: BrowserTimeout) {
                504 to "Browser timed out"
            } catch (_: IllegalArgumentException) {
                400 to "Expected a browser request for a local fixture"
            } catch (error: Exception) {
                System.err.println(error.message)
                502 to "Browser backend failed"
            }
            val bytes = body.encodeToByteArray()
            exchange.responseHeaders.set("Content-Type", if (status == 200) "application/json" else "text/plain")
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        try {
            server.start()
            println("Remote fixture renderer at http://127.0.0.1:38717/render")
            CountDownLatch(1).await()
        } finally {
            server.stop(0)
        }
    }
}
