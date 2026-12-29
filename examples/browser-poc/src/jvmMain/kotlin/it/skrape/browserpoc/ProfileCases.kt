package it.skrape.browserpoc

import com.sun.net.httpserver.HttpServer
import it.skrape.browser.BrowserRequest
import it.skrape.browser.dom.DomRenderProfile
import it.skrape.browser.htmlDocument
import java.net.InetSocketAddress
import kotlin.time.Duration
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal fun String.isProfile() = this == "profile" || this == "profile-loss"

internal fun DomRenderProfile.metrics() = buildJsonObject {
    fun Duration.ms() = inWholeNanoseconds / 1_000_000.0
    put("renderMs", elapsed.ms())
    put("launchMs", launch.ms())
    put("initializationMs", initialization.ms())
    put("parsingMs", parsing.ms())
    put("scriptingMs", scripting.ms())
    put("serializationMs", serialization.ms())
    put("parentWaitMs", parentWait.ms())
    put("transportMs", transport.ms())
    put("requests", requests)
    put("requestBodyBytes", requestBodyBytes)
    put("responseBodyBytes", responseBodyBytes)
    put("snapshotBytes", snapshotBytes)
    put("documents", documents)
    put("scriptErrors", scriptErrors)
}

internal fun offerCases(origin: String) = listOf(
    offerCase(origin, "offer-all"),
    offerCase(origin, "offer-skip", "/theme.css", "/badge.js"),
)

internal fun lossCases(origin: String) = listOf(
    offerCase(origin, "offer-no-style", "/price.css"),
    offerCase(origin, "offer-no-script", "/price.js"),
)

private fun offerCase(origin: String, name: String, vararg skip: String) =
    ComparisonCase(name, BrowserRequest("$origin/offer"), skip = skip.map { origin + it }.toSet()) { page ->
        val price = page.htmlDocument { findSingle("#price").text }
        check(price == "499") { "Expected price 499, got $price" }
    }

// The offer server stays outside the sampled engine process tree.
internal class OfferSite : AutoCloseable {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    val origin = "http://127.0.0.1:${server.address.port}"

    init {
        serve("/offer", "text/html", """
            <link rel="stylesheet" href="/theme.css">
            <link rel="stylesheet" href="/price.css">
            <span id="badge">plain</span><b id="price">pending</b>
            <script src="/badge.js"></script><script src="/price.js"></script>
        """.trimIndent())
        serve("/price.css", "text/css", "#price { color: blue }")
        serve("/price.js", "text/javascript", """
            const price = document.querySelector('#price')
            if (getComputedStyle(price).color === 'blue') price.textContent = '499'
        """.trimIndent())
        // Fixed-size padding makes the body savings reproducible without a third-party asset.
        val padding = "/*" + "x".repeat(32 * 1024) + "*/"
        serve("/theme.css", "text/css", "#badge { color: red }$padding")
        serve("/badge.js", "text/javascript", "document.querySelector('#badge').textContent = 'sale';$padding")
        server.start()
    }

    private fun serve(path: String, mime: String, body: String) {
        val bytes = body.encodeToByteArray()
        server.createContext(path) { exchange ->
            exchange.use {
                it.responseHeaders.set("Content-Type", "$mime; charset=UTF-8")
                it.sendResponseHeaders(200, bytes.size.toLong())
                it.responseBody.write(bytes)
            }
        }
    }

    override fun close() = server.stop(0)
}
