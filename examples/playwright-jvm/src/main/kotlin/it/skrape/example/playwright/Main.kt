package it.skrape.example.playwright

import com.sun.net.httpserver.HttpServer
import it.skrape.browser.Key
import it.skrape.browser.htmlDocument
import it.skrape.browser.playwright.PlaywrightBackend
import it.skrape.browser.remote.RemoteBackend
import it.skrape.browser.remote.RemoteRenderer
import it.skrape.browser.skrapeBlocking
import it.skrape.fetcher.proxyConfig
import kotlinx.coroutines.runBlocking
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import kotlin.system.exitProcess
import kotlin.time.Duration.Companion.seconds

fun main(args: Array<String>) {
    val target = args.singleOrNull() ?: error("Usage: playwright-jvm <http(s) URL | --smoke | --serve>")
    when (target) {
        "--smoke" -> {
            smoke()
            exitProcess(0)
        }
        "--serve" -> serve()
        else -> println(title(target))
    }
}

private fun title(url: String): String = skrapeBlocking(PlaywrightBackend()) {
    request {
        this.url = url
        timeout = 20.seconds
    }
    response { htmlDocument { titleText } }
}

private fun smoke() {
    val backend = PlaywrightBackend()
    runBlocking { backend.prepare() }
    val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    val workers = Executors.newFixedThreadPool(4)
    server.executor = workers
    val base = "http://127.0.0.1:${server.address.port}"
    val origin = "http://origin.test"
    val token = "local-smoke-fixture"
    val gateway = proxyConfig {
        host = "127.0.0.1"
        port = server.address.port
    }
    val renderer = RemoteRenderer(
        backend,
        token,
        allowRequest = { it.url == "$origin/page" && it.proxyProfile == "loopback" },
        proxies = { register("loopback", gateway) },
    )
    server.createContext("/render", renderer)
    server.createContext("/page") { exchange ->
        check(exchange.requestURI.host == "origin.test")
        val html = """
            <!doctype html>
            <form action="/result"><input name="q"><button>Go</button></form>
            <script>
                setTimeout(() => {
                    const ready = document.createElement('p');
                    ready.id = 'ready';
                    document.body.appendChild(ready);
                }, 75);
            </script>
        """.trimIndent().toByteArray()
        exchange.responseHeaders.set("Content-Type", "text/html; charset=UTF-8")
        exchange.sendResponseHeaders(200, html.size.toLong())
        exchange.responseBody.use { it.write(html) }
    }
    server.createContext("/result") { exchange ->
        check(exchange.requestURI.host == "origin.test")
        check(exchange.requestURI.rawQuery == "q=Kotlin+browser")
        val html = "<h1 id='result'>Kotlin</h1>".toByteArray()
        exchange.responseHeaders.set("Content-Type", "text/html; charset=UTF-8")
        exchange.responseHeaders.add("Set-Cookie", "first=1; Path=/")
        exchange.responseHeaders.add("Set-Cookie", "second=2; Path=/")
        exchange.sendResponseHeaders(418, html.size.toLong())
        exchange.responseBody.use { it.write(html) }
    }
    server.start()
    try {
        skrapeBlocking(RemoteBackend("$base/render", token)) {
            request {
                url = "$origin/page"
                proxyProfile("loopback")
                timeout = 20.seconds
                actions {
                    waitFor("#ready")
                    fill("input", "Kotlin")
                    javascript("document.querySelector('input').value += ' browser'")
                    press(Key.Enter)
                    waitFor("#result")
                }
            }
            response {
                check(url == "$origin/result?q=Kotlin+browser")
                val http = checkNotNull(navigation)
                check(http.responseUrl == url && http.status == 418)
                check(http.cookiesFor(url).map { it.name }.toSet() == setOf("first", "second"))
                check(htmlDocument { findFirst("#result").text } == "Kotlin")
            }
        }
        println("Published Remote and Playwright backends submitted the form through the loopback proxy")
    } finally {
        server.stop(0)
        workers.shutdownNow()
    }
}
