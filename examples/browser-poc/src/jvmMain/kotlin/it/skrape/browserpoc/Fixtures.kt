package it.skrape.browserpoc

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress

internal class Fixtures(port: Int = 0) : AutoCloseable {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", port), 0)

    val baseUrl = "http://127.0.0.1:" + server.address.port

    init {
        server.createContext("/static") { it.send("text/html", "<h1 id='static'>Static fixture</h1>") }
        server.createContext("/plain-form") {
            it.send("text/html", """<form action="/plain-result">
                <input name="q"><button type="submit">Search</button>
                </form>""".trimIndent())
        }
        server.createContext("/plain-result") {
            if (it.requestURI.rawQuery == "q=Kotlin") {
                it.send("text/html", "<h1 id='plain-result'>Kotlin</h1>")
            } else {
                it.send("text/html", "<h1>Unexpected form data</h1>", status = 400)
            }
        }
        server.createContext("/mobile-form") {
            it.send("text/html", """
                <!doctype html>
                <form action="/mobile-result"><input name="q"><button type="submit">Submit</button></form>
                <script>
                    window.skrapeFixtureTransform = value => value + '-javascript';
                    setTimeout(() => {
                        const ready = document.createElement('p');
                        ready.id = 'ready';
                        document.body.append(ready);
                    }, 60);
                </script>
            """.trimIndent())
        }
        server.createContext("/mobile-result") {
            if (it.requestURI.rawQuery == "q=mobile-javascript") {
                it.send("text/html", "<h1 id='mobile-result'>mobile-javascript</h1>", status = 418)
            } else {
                it.send("text/html", "<h1>Unexpected form data</h1>", status = 400)
            }
        }
        server.createContext("/start") {
            it.responseHeaders.set("Location", "/page")
            it.sendResponseHeaders(302, -1)
            it.close()
        }
        for (path in listOf("/page", "/csp-page")) {
            server.createContext(path) {
                if (path == "/csp-page") {
                    it.responseHeaders.set("Content-Security-Policy", "script-src 'self'")
                }
                it.responseHeaders.add("Set-Cookie", "first=one; Path=/; HttpOnly")
                it.responseHeaders.add("Set-Cookie", "second=two; Path=/")
                it.responseHeaders.set("X-Fixture", "navigation")
                it.send(
                    "text/html",
                    """
                        <!doctype html>
                        <title>Browser comparison</title>
                        <form><input name="name"><button type="submit">Apply</button></form>
                        <script type="module" src="/main.js"></script>
                    """.trimIndent(),
                    status = 418,
                )
            }
        }
        server.createContext("/main.js") {
            it.send(
                "text/javascript",
                """
                    import {delay} from './support.js';
                    const form = document.querySelector('form');
                    window.skrapeFixtureTransform = name => name + '-javascript';
                    form.addEventListener('input', event => {
                        form.dataset.trustedInput = String(event.isTrusted);
                    });
                    form.addEventListener('keydown', event => {
                        if (event.key === 'Enter') form.dataset.trustedEnter = String(event.isTrusted);
                    });
                    form.querySelector('button').addEventListener('click', event => {
                        form.dataset.trustedClick = String(event.isTrusted);
                    });
                    form.addEventListener('submit', event => {
                        event.preventDefault();
                        append('submitted', 'submitted:' + new FormData(form).get('name'));
                    });
                    await delay(80);
                    append('ready', await (await fetch('/message')).text());

                    function append(id, text) {
                        const element = document.createElement('p');
                        element.id = id;
                        element.textContent = text;
                        document.body.append(element);
                    }
                """.trimIndent(),
            )
        }
        server.createContext("/support.js") {
            it.send("text/javascript", "export const delay = ms => new Promise(resolve => setTimeout(resolve, ms));")
        }
        server.createContext("/message") { it.send("text/plain", "async fetch completed") }
        server.start()
    }

    override fun close() = server.stop(0)

    private fun HttpExchange.send(contentType: String, body: String, status: Int = 200) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        responseHeaders.set("Content-Type", "$contentType; charset=utf-8")
        sendResponseHeaders(status, bytes.size.toLong())
        responseBody.use { it.write(bytes) }
    }
}
