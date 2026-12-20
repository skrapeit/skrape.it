package it.skrape.browserpoc

import it.skrape.browser.BrowserBackend
import it.skrape.browser.remote.RemoteRenderer
import it.skrape.fixtures.Fixtures
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.CountDownLatch

internal fun serveRemoteFixture(backend: BrowserBackend) {
    Fixtures(port = 38716).use { fixtures ->
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 38717), 0)
        val urls = setOf(fixtures.baseUrl + "/start", fixtures.baseUrl + "/static")
        server.createContext("/render", RemoteRenderer(backend, "fixture", allowRequest = { it.url in urls }))
        try {
            server.start()
            println("Remote fixture renderer at http://127.0.0.1:38717/render")
            CountDownLatch(1).await()
        } finally {
            server.stop(0)
        }
    }
}
