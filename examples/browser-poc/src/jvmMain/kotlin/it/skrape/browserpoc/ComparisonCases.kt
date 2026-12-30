package it.skrape.browserpoc

import com.sun.net.httpserver.HttpServer
import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.Key
import it.skrape.browser.dom.DomBackend
import it.skrape.browser.dom.DomRenderProfile
import it.skrape.browser.dom.renderWithProfile
import it.skrape.browser.htmlDocument
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.seconds

internal class ComparisonCase(
    val name: String,
    val request: BrowserRequest,
    private val checkpoint: (() -> Int)? = null,
    private val skip: Set<String> = emptySet(),
    val verify: (BrowserSnapshot) -> Unit,
) {
    suspend fun run(backend: BrowserBackend, report: ((DomRenderProfile) -> Unit)? = null): String {
        require(skip.isEmpty() || report != null)
        val before = checkpoint?.invoke()
        val page = try {
            if (report != null) {
                require(backend is DomBackend)
                val selected = if (skip.isEmpty()) backend else backend.withSkippedResources(skip)
                val profile = selected.renderWithProfile(request.snapshot())
                report(profile)
                check(profile.scriptErrors == 0) { "Script error during profile" }
                profile.snapshot
            } else if (backend is DomBackend) {
                val trace = backend.renderWithTrace(request.snapshot())
                check(trace.scriptErrors.isEmpty()) { "Script error: ${trace.scriptErrors.first()}" }
                trace.snapshot
            } else {
                backend.render(request.snapshot())
            }
        } catch (e: BrowserTimeout) {
            if (checkpoint != null && checkpoint() != before && backend !is DomBackend) return "expected-timeout"
            throw e
        } catch (e: BrowserFailure) {
            // domBrowser drains virtual timers and reports a miss without waiting for wall time.
            if (checkpoint != null && checkpoint() != before && backend is DomBackend &&
                e.cause?.message == "Error: missing target") {
                return "expected-missing"
            }
            throw e
        }
        check(checkpoint == null) { "Missing selector unexpectedly succeeded" }
        verify(page)
        return "pass"
    }
}

// A navigation or startup timeout must not pass the negative case. Only the script immediately
// before the missing-selector wait can reach this checkpoint on the worker's loopback origin.
internal class MissingPage : AutoCloseable {
    val hits = AtomicInteger()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/page") { exchange ->
            exchange.use {
                val body = "<h1 id='static'>Ready</h1>".encodeToByteArray()
                it.responseHeaders.set("Content-Type", "text/html")
                it.sendResponseHeaders(200, body.size.toLong())
                it.responseBody.write(body)
            }
        }
        createContext("/armed") { exchange ->
            exchange.use {
                hits.incrementAndGet()
                it.sendResponseHeaders(204, -1)
            }
        }
        start()
    }
    val origin = "http://127.0.0.1:${server.address.port}"
    override fun close() = server.stop(0)
}

internal fun smokeCases(origin: String, missing: MissingPage? = null): List<ComparisonCase> {
    val start = "$origin/start"
    fun submit(enter: Boolean): ComparisonCase {
        val value = if (enter) "keyboard" else "skrape \"it\""
        val request = BrowserRequest(start).apply {
            actions {
                waitFor("#ready")
                fill("input[name=name]", value)
                if (enter) press(Key.Enter) else click("button")
                waitFor("#submitted")
            }
        }
        return ComparisonCase(if (enter) "enter" else "click", request) { page ->
            check(page.htmlDocument { findSingle("#submitted").text } == "submitted:$value")
        }
    }

    return listOf(
        ComparisonCase("static", BrowserRequest("$origin/static")) { page ->
            check(page.htmlDocument { findSingle("#static").text } == "Static fixture")
        },
        ComparisonCase("redirect-headers", BrowserRequest(start)) { page ->
            check(page.url == "$origin/page")
            val navigation = checkNotNull(page.navigation)
            check(navigation.status == 418)
            check(navigation.headers.any { (key, value) -> key.equals("X-Fixture", true) && value == "navigation" })
            check(navigation.headers.count { (key, _) -> key.equals("Set-Cookie", true) } == 2)
            check(navigation.cookiesFor(page.url).associate { it.name to it.value } ==
                mapOf("first" to "one", "second" to "two"))
        },
        ComparisonCase("script-form", BrowserRequest("$origin/plain-form").apply {
            actions {
                fill("input[name=q]", "before")
                javascript("document.querySelector('input[name=q]').value = 'Kotlin'")
                click("button[type=submit]")
                waitFor("#plain-result")
            }
        }) { page ->
            check(page.url == "$origin/plain-result?q=Kotlin")
            check(page.htmlDocument { findSingle("#plain-result").text } == "Kotlin")
        },
        ComparisonCase("module-fetch", BrowserRequest(start).apply {
            actions { waitFor("#ready") }
        }) { page ->
            check(page.htmlDocument { findSingle("#ready").text } == "async fetch completed")
        },
        submit(enter = false),
        submit(enter = true),
        ComparisonCase("missing-selector", BrowserRequest("${missing?.origin ?: origin}/page", timeout = 2.seconds).apply {
            actions {
                javascript("if (!document.querySelector('#static')) throw Error('Wrong fixture'); fetch('/armed')")
                waitFor("#missing")
            }
        }, checkpoint = { missing?.hits?.get() ?: 0 }) {},
    )
}
