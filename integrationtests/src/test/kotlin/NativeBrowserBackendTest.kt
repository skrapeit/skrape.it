import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import it.skrape.browser.BrowserActions
import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSupport
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.Key
import it.skrape.browser.NavigationCapabilities
import it.skrape.browser.cdp.CdpBackend
import it.skrape.browser.htmlDocument
import it.skrape.browser.lightpanda.LightpandaBackend
import it.skrape.browser.skrape
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode.SAME_THREAD
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.net.InetSocketAddress
import java.nio.file.Path
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.isEqualTo
import strikt.assertions.isNotEmpty
import strikt.assertions.isNull
import strikt.assertions.isTrue

@Tag("native-browser-runtime")
@Execution(SAME_THREAD)
@TestInstance(PER_CLASS)
class NativeBrowserBackendTest {
    @BeforeAll
    fun renderWithTheConfiguredLightpandaRuntime(): Unit = NativeBrowserFixture().use { fixture ->
        val page = runBlocking {
            backend("lightpanda").render(BrowserRequest(fixture.url + "/form", timeoutMillis = 15_000))
        }
        expectThat(page.navigation?.status).isEqualTo(200)
    }

    @ParameterizedTest
    @ValueSource(strings = ["cdp", "lightpanda"])
    fun exposesFinalResponseForRenderOnly(name: String): Unit = NativeBrowserFixture().use { fixture ->
        val engine = backend(name)
        val expected = if (name == "cdp") BrowserSupport.CONDITIONAL else BrowserSupport.GUARANTEED
        expectThat(engine.capabilities().navigation)
            .isEqualTo(NavigationCapabilities(expected))
        val snapshot = runBlocking {
            engine.render(BrowserRequest(fixture.url + "/start", timeoutMillis = 15_000))
        }
        expectThat(snapshot.url).isEqualTo(fixture.url + "/form")
        val navigation = checkNotNull(snapshot.navigation)
        expectThat(navigation.responseUrl).isEqualTo(snapshot.url)
        expectThat(navigation.cookiesFor(snapshot.url).map { it.name }.toSet()).isEqualTo(setOf("initial", "visit"))
    }

    @ParameterizedTest
    @ValueSource(strings = ["cdp", "lightpanda"])
    fun submitsByClick(name: String) = checkForm(name) { click("button") }

    @ParameterizedTest
    @ValueSource(strings = ["cdp", "lightpanda"])
    fun submitsByEnter(name: String) = checkForm(name) { press(Key.Enter) }

    private fun checkForm(name: String, submit: BrowserActions.() -> Unit) = NativeBrowserFixture().use { fixture ->
        runBlocking<Unit> {
            skrape(backend(name)) {
                request {
                    url = fixture.url + "/start"
                    timeoutMillis = 15_000
                    actions {
                        waitFor("#ready")
                        fill("input", "Kotlin")
                        javascript("document.querySelector('input').value += ' browser'")
                        submit()
                        waitFor("#result")
                    }
                }
                response {
                    expectThat(url).isEqualTo(fixture.url + "/result?q=Kotlin+browser")
                    expectThat(htmlDocument { findFirst("#result").text }).isEqualTo("Kotlin browser")
                    if (name == "cdp") {
                        val http = checkNotNull(navigation)
                        expectThat(http.responseUrl).isEqualTo(url)
                        expectThat(http.status).isEqualTo(418)
                        expectThat(http.cookiesFor(url).map { it.name }.toSet()).isEqualTo(setOf("sent", "accepted"))
                    } else {
                        expectThat(navigation).isNull()
                    }
                }
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = ["cdp", "lightpanda"])
    fun boundsAStalledJavaScriptAction(name: String): Unit = NativeBrowserFixture().use { fixture ->
        expectThrows<BrowserTimeout> {
            val request = BrowserRequest(fixture.url + "/form", timeoutMillis = 5_000)
            request.actions { javascript("while (true) {}") }
            backend(name).render(request)
        }
        expectThat(fixture.opened.isCompleted)
            .describedAs("The browser reached the fixture before timing out")
            .isTrue()
    }

    @ParameterizedTest
    @ValueSource(strings = ["cdp", "lightpanda"])
    fun reapsBrowserProcessesOnCancellation(name: String): Unit = NativeBrowserFixture().use { fixture ->
        runBlocking {
            val initial = childProcesses().map(ProcessHandle::pid).toSet()
            val request = BrowserRequest(fixture.url + "/form", timeoutMillis = 20_000)
            request.actions { waitFor("#ready"); waitFor("#never") }
            val job = launch { backend(name).render(request) }
            withTimeout(12.seconds) { fixture.opened.await() }
            val started = childProcesses().filter { it.pid() !in initial }
            expectThat(started).describedAs("Expected an active browser process").isNotEmpty()
            withTimeout(5.seconds) {
                job.cancelAndJoin()
                while (started.any(ProcessHandle::isAlive)) delay(25.milliseconds)
            }
            expectThat(job.isCancelled).isTrue()
        }
    }

    private fun backend(name: String): BrowserBackend = when (name) {
        "cdp" -> CdpBackend(configuredExecutable("SKRAPE_CHROMIUM"))
        "lightpanda" -> LightpandaBackend(System.getenv("SKRAPE_LIGHTPANDA")?.let(Path::of))
        else -> error("Unknown backend $name")
    }

    private fun configuredExecutable(variable: String): Path =
        Path.of(checkNotNull(System.getenv(variable)) { "Set $variable for browser runtime tests" })

    private fun childProcesses(): List<ProcessHandle> =
        ProcessHandle.current().descendants().use { it.toList() }
}

internal class NativeBrowserFixture : AutoCloseable {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    val url: String get() = "http://127.0.0.1:${server.address.port}"
    val opened = CompletableDeferred<Unit>()

    init {
        server.createContext("/start") { it.redirect("/form") }
        server.createContext("/form") {
            opened.complete(Unit)
            it.responseHeaders.add("Set-Cookie", "initial=1; Path=/")
            it.responseHeaders.add("Set-Cookie", "visit=2; Path=/")
            it.reply(200, """
                <!doctype html>
                <form action="/submit"><input name="q"><button>Go</button></form>
                <script>
                    setTimeout(() => {
                        const ready = document.createElement('p');
                        ready.id = 'ready';
                        document.body.appendChild(ready);
                    }, 50);
                </script>
            """.trimIndent())
        }
        server.createContext("/submit") { it.redirect("/result?" + it.requestURI.rawQuery) }
        server.createContext("/result") {
            it.responseHeaders.add("Set-Cookie", "sent=1; Path=/")
            it.responseHeaders.add("Set-Cookie", "accepted=2; Path=/")
            it.reply(418, "<h1 id=result>Kotlin browser</h1><iframe src=/subframe></iframe>")
        }
        server.createContext("/subframe") { it.reply(503, "<title>subframe</title>") }
        server.start()
    }

    private fun HttpExchange.redirect(location: String) {
        responseHeaders.set("Location", location)
        sendResponseHeaders(302, -1)
        close()
    }

    private fun HttpExchange.reply(status: Int, html: String) {
        val bytes = html.toByteArray()
        responseHeaders.set("Content-Type", "text/html; charset=UTF-8")
        sendResponseHeaders(status, bytes.size.toLong())
        responseBody.use { it.write(bytes) }
    }

    override fun close() = server.stop(0)
}
