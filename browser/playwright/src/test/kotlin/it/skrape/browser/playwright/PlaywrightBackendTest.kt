package it.skrape.browser.playwright

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import it.skrape.browser.BrowserActions
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.Key
import it.skrape.browser.htmlDocument
import it.skrape.browser.skrape
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode.SAME_THREAD
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.Executors

class PlaywrightConfigurationTest {
    @Test
    fun rejectsInvalidExecutableBeforeStartingTheDriver() {
        val missing = Files.createTempDirectory("skrape-playwright-test")
        try {
            val error = assertThrows<IllegalArgumentException> {
                runBlocking {
                    val backend = PlaywrightBackend(missing.resolve("missing"))
                    backend.render(BrowserRequest("http://example.test/"))
                }
            }
            assertTrue(error.message.orEmpty().contains("Chromium executable"))
        } finally {
            Files.delete(missing)
        }
    }
}

@Tag("playwright-runtime")
@Execution(SAME_THREAD)
class PlaywrightBackendTest {
    companion object {
        @BeforeAll
        @JvmStatic
        fun renderWithTheDefaultRuntime() = withFixture { fixture ->
            val page = PlaywrightBackend().render(BrowserRequest(fixture.url + "/page", timeoutMillis = 15_000))
            assertTrue(page.html.contains("<title>Fixture</title>"))
        }
    }

    @Test
    fun returnsMetadataAfterClick() = checkFormDestination { click("button") }

    @Test
    fun returnsMetadataAfterEnter() = checkFormDestination { press(Key.Enter) }

    private fun checkFormDestination(submit: BrowserActions.() -> Unit) = withFixture { fixture ->
        val snapshot = skrape(PlaywrightBackend()) {
            request {
                url = fixture.url + "/start"
                timeoutMillis = 20_000
                actions {
                    waitFor("#ready")
                    fill("input", "Kotlin")
                    javascript("""
                        document.querySelector('input').value += ' browser'
                    """)
                    submit()
                    waitFor("#result")
                    waitFor("iframe[data-loaded]")
                }
            }
            response { this }
        }

        val navigation = checkNotNull(snapshot.navigation)
        assertEquals(fixture.url + "/result?q=Kotlin+browser", snapshot.url)
        assertEquals(snapshot.url, navigation.responseUrl)
        assertEquals(418, navigation.status)
        assertEquals(
            listOf("first", "second"),
            navigation.headers.filter { it.first.equals("X-Trace", ignoreCase = true) }.map { it.second },
        )
        assertEquals(setOf("received", "session"), navigation.cookiesFor(snapshot.url).map { it.name }.toSet())
        assertEquals("Kotlin browser", snapshot.htmlDocument { findFirst("#result").text })
    }

    @Test
    fun doesNotReuseOldMetadataWhenHistoryApiReturnsToAPreviousUrl() = withFixture { fixture ->
        skrape(PlaywrightBackend()) {
            request {
                url = fixture.url + "/page"
                timeoutMillis = 20_000
                actions {
                    click("a")
                    waitFor("#next")
                    javascript("history.pushState(null, '', '/page')")
                }
            }
            response {
                assertEquals(fixture.url + "/page", url)
                assertEquals("Next", htmlDocument { findFirst("#next").text })
                assertEquals(null, navigation)
            }
        }
    }

    @Test
    fun isolatesCookiesAcrossParallelRequests() = withFixture { fixture ->
        val backend = PlaywrightBackend()
        suspend fun scrapeCookie(value: String): String = skrape(backend) {
            request {
                url = fixture.url + "/page"
                timeoutMillis = 20_000
                actions {
                    javascript("""
                        const seen = document.createElement('p')
                        seen.id = 'observed'
                        seen.textContent = document.cookie || 'empty'
                        document.body.appendChild(seen)
                        document.cookie = 'session=$value'
                    """)
                }
            }
            response { htmlDocument { findFirst("#observed").text } }
        }
        val first = async { scrapeCookie("first") }
        val second = async { scrapeCookie("second") }
        assertEquals(listOf("empty", "empty"), listOf(first.await(), second.await()))
        assertEquals("empty", scrapeCookie("third"))
    }

    @Test
    fun timesOutAnUnreachableSelector() = checkActionTimeout { waitFor("#never") }

    @Test
    fun timesOutJavaScriptThatDoesNotReturn() = checkActionTimeout { javascript("while (true) {}") }

    private fun checkActionTimeout(action: BrowserActions.() -> Unit) = withFixture { fixture ->
        val error = runCatching {
            PlaywrightBackend().render(BrowserRequest(fixture.url + "/page", timeoutMillis = 6_000).apply {
                actions(action)
            })
        }.exceptionOrNull()
        assertTrue(error is BrowserTimeout, "Expected BrowserTimeout but got $error")
        assertTrue(fixture.opened.isCompleted, "Chromium should reach the fixture before the action times out")
    }

    @Test
    fun reapsBrowserProcessesWhenTheCallerCancels() = withFixture { fixture ->
        val existing = childProcesses().map(ProcessHandle::pid).toSet()
        val job = launch {
            PlaywrightBackend().render(BrowserRequest(fixture.url + "/page", timeoutMillis = 20_000).apply {
                actions { waitFor("#never") }
            })
        }
        withTimeout(15_000) { fixture.opened.await() }
        val spawned = childProcesses().filter { it.pid() !in existing }
        assertFalse(spawned.isEmpty(), "Expected an active Playwright process")
        withTimeout(7_000) {
            job.cancelAndJoin()
            while (spawned.any(ProcessHandle::isAlive)) delay(25)
        }
        assertTrue(job.isCancelled)
    }

    private fun childProcesses(): List<ProcessHandle> =
        ProcessHandle.current().descendants().use { it.toList() }
}

private fun withFixture(block: suspend kotlinx.coroutines.CoroutineScope.(Fixture) -> Unit) =
    Fixture().use { fixture -> runBlocking { block(fixture) } }

private class Fixture : AutoCloseable {
    private val executor = Executors.newCachedThreadPool()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        executor = this@Fixture.executor
    }
    val opened = CompletableDeferred<Unit>()
    val url: String get() = "http://127.0.0.1:${server.address.port}"

    init {
        server.createContext("/start") { it.redirect("/form") }
        server.createContext("/form") {
            it.reply(200, """
                <!doctype html>
                <form action="/submit"><input name="q"><button>go</button></form>
                <script>
                    setTimeout(() => {
                        const ready = document.createElement('p')
                        ready.id = 'ready'
                        document.body.appendChild(ready)
                    }, 50)
                </script>
            """.trimIndent())
        }
        server.createContext("/submit") { it.redirect("/result?" + it.requestURI.rawQuery) }
        server.createContext("/result") {
            it.responseHeaders.add("X-Trace", "first")
            it.responseHeaders.add("X-Trace", "second")
            it.responseHeaders.add("Set-Cookie", "received=1; Path=/")
            it.responseHeaders.add("Set-Cookie", "session=abc; HttpOnly; Path=/")
            it.reply(418, """
                <!doctype html>
                <h1 id="result">Kotlin browser</h1>
                <iframe src="/subframe" onload="this.setAttribute('data-loaded', '')"></iframe>
            """.trimIndent())
        }
        server.createContext("/subframe") { it.reply(503, "<title>subframe</title>") }
        server.createContext("/page") {
            opened.complete(Unit)
            it.reply(200, """<!doctype html><title>Fixture</title><a href="/next">Continue</a>""")
        }
        server.createContext("/next") { it.reply(201, "<!doctype html><p id=next>Next</p>") }
        server.start()
    }

    override fun close() {
        server.stop(0)
        executor.shutdownNow()
    }

    private fun HttpExchange.redirect(location: String) {
        responseHeaders.set("Location", location)
        sendResponseHeaders(302, -1)
        close()
    }

    private fun HttpExchange.reply(status: Int, html: String) {
        val body = html.toByteArray()
        responseHeaders.set("Content-Type", "text/html; charset=UTF-8")
        sendResponseHeaders(status, body.size.toLong())
        responseBody.use { it.write(body) }
    }
}
