package it.skrape.example.playwright

import com.sun.net.httpserver.HttpServer
import it.skrape.browser.playwright.PlaywrightBackend
import it.skrape.browser.remote.RemoteRenderer
import kotlinx.coroutines.runBlocking
import java.net.InetSocketAddress
import java.net.URI
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

internal fun serve() {
    val token = requireNotNull(System.getenv("SKRAPE_RENDER_TOKEN")) { "Set SKRAPE_RENDER_TOKEN" }
    val allowed = requireNotNull(System.getenv("SKRAPE_RENDER_ORIGINS")) { "Set SKRAPE_RENDER_ORIGINS" }
        .split(',').map { requireNotNull(origin(it.trim())) { "Expected HTTP(S) origins in SKRAPE_RENDER_ORIGINS" } }
        .toSet()
    val host = System.getenv("SKRAPE_RENDER_HOST") ?: "127.0.0.1"
    val backend = PlaywrightBackend()
    runBlocking { backend.prepare() }
    val server = HttpServer.create(InetSocketAddress(host, 8080), 16)
    val workers = Executors.newFixedThreadPool(4)
    server.executor = workers
    server.createContext("/render", RemoteRenderer(backend, token, allowRequest = {
        origin(it.url) in allowed
    }))
    Runtime.getRuntime().addShutdownHook(Thread {
        server.stop(1)
        workers.shutdownNow()
    })
    server.start()
    println("skrape.it renderer listening on $host:8080/render")
    CountDownLatch(1).await()
}

private fun origin(value: String): URI? = runCatching {
    val url = URI(value)
    val scheme = url.scheme.lowercase()
    require(scheme == "http" || scheme == "https")
    val defaultPort = if (scheme == "https") 443 else 80
    URI(scheme, null, requireNotNull(url.host).lowercase(), url.port.takeIf { it >= 0 } ?: defaultPort, null, null, null)
}.getOrNull()
