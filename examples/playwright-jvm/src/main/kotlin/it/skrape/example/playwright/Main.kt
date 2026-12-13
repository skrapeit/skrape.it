package it.skrape.example.playwright

import com.sun.net.httpserver.HttpServer
import it.skrape.browser.Key
import it.skrape.browser.htmlDocument
import it.skrape.browser.playwright.PlaywrightBackend
import it.skrape.browser.skrapeBlocking
import java.net.InetSocketAddress

fun main(args: Array<String>) {
    val target = args.singleOrNull() ?: error("Usage: playwright-jvm <http(s) URL | --smoke>")
    if (target == "--smoke") smoke() else println(title(target))
}

private fun title(url: String): String = skrapeBlocking(PlaywrightBackend()) {
    request {
        this.url = url
        timeoutMillis = 20_000
    }
    response { htmlDocument { titleText } }
}

private fun smoke() {
    val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    server.createContext("/page") { exchange ->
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
        check(exchange.requestURI.rawQuery == "q=Kotlin")
        val html = "<h1 id='result'>Kotlin</h1>".toByteArray()
        exchange.responseHeaders.set("Content-Type", "text/html; charset=UTF-8")
        exchange.responseHeaders.add("Set-Cookie", "first=1; Path=/")
        exchange.responseHeaders.add("Set-Cookie", "second=2; Path=/")
        exchange.sendResponseHeaders(418, html.size.toLong())
        exchange.responseBody.use { it.write(html) }
    }
    server.start()
    try {
        val base = "http://127.0.0.1:${server.address.port}"
        skrapeBlocking(PlaywrightBackend()) {
            request {
                url = "$base/page"
                timeoutMillis = 20_000
                actions {
                    waitFor("#ready")
                    fill("input", "Kotlin")
                    press(Key.Enter)
                    waitFor("#result")
                }
            }
            response {
                check(url == "$base/result?q=Kotlin")
                val http = checkNotNull(navigation)
                check(http.responseUrl == url && http.status == 418)
                check(http.cookiesFor(url).map { it.name }.toSet() == setOf("first", "second"))
                check(htmlDocument { findFirst("#result").text } == "Kotlin")
            }
        }
        println("Published Playwright backend rendered and submitted the JavaScript fixture")
    } finally {
        server.stop(0)
    }
}
