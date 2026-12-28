package it.skrape.verification

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.serialization.json.*
import java.net.HttpURLConnection.*
import java.net.InetSocketAddress
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

private const val PORT = 18765
private const val SLOW_SECONDS = 3L
private const val PAGE = """<title>Published library</title><link rel="canonical" href="article">
<a href="article">Article</a>"""
private const val PROXY_PROFILE = "residential-de"
private val credentials = "Basic " + Base64.getEncoder().encodeToString("user:pass:@%".toByteArray())

internal fun main() {
    val server = HttpServer.create(InetSocketAddress("127.0.0.1", PORT), 0)
    val workers = Executors.newCachedThreadPool()
    server.executor = workers
    server.createContext("/") { exchange -> exchange.use { it.handleRequest() } }
    Runtime.getRuntime().addShutdownHook(Thread {
        server.stop(0)
        workers.shutdownNow()
    })
    server.start()
    println("Consumer fixture listening at http://127.0.0.1:$PORT")
}

private fun HttpExchange.handleRequest() {
    responseHeaders.set("Access-Control-Allow-Origin", "*")
    when {
        requestMethod == "GET" -> page(requestURI.toString())
        requestURI.toString() != "/render" -> sendResponseHeaders(HTTP_NOT_FOUND, -1)
        requestMethod == "OPTIONS" -> {
            responseHeaders.set("Access-Control-Allow-Methods", "POST")
            responseHeaders.set("Access-Control-Allow-Headers", "Authorization, Content-Type")
            sendResponseHeaders(HTTP_NO_CONTENT, -1)
        }
        requestMethod == "POST" -> render()
        else -> sendResponseHeaders(HTTP_BAD_METHOD, -1)
    }
}

private fun HttpExchange.page(path: String) {
    when (path) {
        "http://origin.test/page" -> if (requestHeaders.getFirst("Proxy-Authorization") == credentials) {
            html(PAGE)
        } else {
            responseHeaders.set("Proxy-Authenticate", """Basic realm="fixture"""")
            sendResponseHeaders(HTTP_PROXY_AUTH, -1)
        }
        "/slow" -> TimeUnit.SECONDS.sleep(SLOW_SECONDS)
        "/redirect" -> redirect("/redirected/hop")
        "/redirected/hop" -> redirect("page")
        "/page", "/redirected/page" -> html(PAGE)
        "/front-page" -> html(
            """<span class="titleline"><a href="item?id=42">Ask HN: What are you building?</a></span>""",
        )
        "/article" -> html("""<h1>News</h1><p class="author">Alex</p>""")
        "/anonymous" -> html("<h1>News</h1>")
        else -> sendResponseHeaders(HTTP_NOT_FOUND, -1)
    }
}

private fun HttpExchange.redirect(location: String) {
    responseHeaders.set("Location", location)
    sendResponseHeaders(HTTP_MOVED_TEMP, -1)
}

private fun HttpExchange.html(body: String) {
    responseHeaders.apply {
        set("Access-Control-Expose-Headers", "X-Trace")
        add("X-Trace", "first")
        add("X-Trace", "second")
        add("Set-Cookie", "first=one; HttpOnly")
        add("Set-Cookie", "second=two; Expires=Wed, 21 Oct 2037 07:28:00 GMT")
    }
    respond("text/html; charset=utf-8", body)
}

private fun HttpExchange.respond(type: String, body: String) {
    val bytes = body.toByteArray()
    responseHeaders.set("Content-Type", type)
    sendResponseHeaders(HTTP_OK, bytes.size.toLong())
    responseBody.write(bytes)
}

private fun HttpExchange.render() {
    val payload = Json.parseToJsonElement(requestBody.bufferedReader().readText()).jsonObject
    val proxy = payload["proxyProfile"] == JsonPrimitive(PROXY_PROFILE)
    val version = if (proxy) 2 else 1
    val profile = if (proxy) """, "proxyProfile": "$PROXY_PROFILE"""" else ""
    val expected = Json.parseToJsonElement(
        """{
            "version": $version, "url": "https://example.test/form", "timeoutMillis": 5000,
            "steps": [
                {"type": "fill", "selector": "input", "value": "Kotlin"},
                {"type": "press", "key": "Enter"}
            ]$profile
        }""",
    )
    if (requestHeaders.getFirst("Authorization") != "Bearer test-fixture" || payload != expected) {
        sendResponseHeaders(HTTP_BAD_REQUEST, -1)
        return
    }
    val url = "https://example.test/result"
    respond(
        "application/json",
        """{
            "version": $version, "url": "$url", "html": "<title>Remote rendered</title>",
            "navigation": {
                "status": 418, "statusText": "Teapot", "responseUrl": "$url",
                "headers": [["Set-Cookie", "first=one; HttpOnly"], ["Set-Cookie", "second=two"]]
            }
        }""",
    )
}
