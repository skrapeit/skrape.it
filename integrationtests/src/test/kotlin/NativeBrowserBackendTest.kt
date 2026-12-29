import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import it.skrape.browser.BrowserActions
import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSupport
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.Key
import it.skrape.browser.NavigationCapabilities
import it.skrape.browser.cdp.CdpBackend
import it.skrape.browser.htmlDocument
import it.skrape.browser.plan
import it.skrape.browser.render
import it.skrape.browser.lightpanda.LightpandaBackend
import it.skrape.browser.skrape
import it.skrape.test.BrowserProxyContract
import it.skrape.test.ProxyFixture
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode.SAME_THREAD
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.contains
import strikt.assertions.isEqualTo
import strikt.assertions.isFalse
import strikt.assertions.isNotEmpty
import strikt.assertions.isNotNull
import strikt.assertions.isNull
import strikt.assertions.isTrue
import strikt.assertions.message

@Tag("native-browser-runtime")
@Execution(SAME_THREAD)
@TestInstance(PER_CLASS)
class NativeBrowserBackendTest : BrowserProxyContract(chromium()) {
    @BeforeAll
    suspend fun renderWithTheConfiguredLightpandaRuntime(): Unit = NativeBrowserFixture().use { fixture ->
        val page = backend("lightpanda").render(BrowserRequest(fixture.url + "/form", timeout = 15.seconds))
        expectThat(page.navigation?.status).isEqualTo(200)
    }

    @ParameterizedTest
    @ValueSource(strings = ["cdp", "lightpanda"])
    suspend fun exposesFinalResponseForRenderOnly(name: String) {
        val expected = if (name == "cdp") BrowserSupport.CONDITIONAL else BrowserSupport.GUARANTEED
        NativeBrowserChecks(backend(name)).checkFinalResponse(expected)
    }

    @ParameterizedTest
    @ValueSource(strings = ["cdp", "lightpanda"])
    suspend fun routesTheCompleteRenderThroughTheProxy(name: String) {
        val browser = backend(name)
        browser.checkProxyRouting()
        ProxyFixture().use { fixture ->
            val page = browser.render(BrowserRequest(fixture.url + "/page", timeout = 15.seconds).apply {
                proxy = fixture.endpoint
                actions {
                    waitFor("#ready")
                    click("#next")
                    waitFor("#result")
                }
            })
            expectThat(page.url).isEqualTo(fixture.url + "/result")
            expectThat(fixture.proxyRequests.any { it.path == "/result" }).isTrue()
        }
    }

    @Test
    suspend fun chromiumInteractsWithNestedOpenRootsAndSerializesOnlyLightDom() {
        val result = components {
            waitFor("#query")
            fill("#query", "Kotlin")
            click("#apply")
        }
        result.htmlDocument {
            expectThat(findSingle("output").text).isEqualTo("Kotlin")
            expectThat(findFirstOrNull("#query") { text }).isNull()
            expectThat(findFirstOrNull("#apply") { text }).isNull()
        }
    }

    @Test
    suspend fun chromiumPrefersDocumentThenOpenRootsInBreadthFirstHostOrder() {
        val result = components {
            // The delayed input adds a row above the document button.
            waitFor("#query")
            click(".choice")
            javascript("document.querySelector('.choice').remove()")
            click(".choice")
            javascript("document.querySelector('#first').shadowRoot.querySelector('.choice').remove()")
            click(".choice")
        }
        expectThat(result.htmlDocument { findSingle("output").text }).isEqualTo("document first second")
    }

    @Test
    suspend fun chromiumRechecksTheFirstMatchWhenAConnectedButtonLosesPriorityDuringLayout() {
        val result = components { click("#current") }
        expectThat(result.htmlDocument { findSingle("output").text }).isEqualTo("latest")
    }

    @ParameterizedTest
    @ValueSource(ints = [0, 250])
    suspend fun chromiumClicksAnOpenHostAndWaitsForItsMovingControlToSettle(delayMillis: Int) {
        val result = components {
            // Start the animation only after the delayed input has moved the host into place.
            waitFor("#query")
            javascript("document.querySelector('#start').dataset.delay = '$delayMillis'")
            click("#start")
            waitFor("#moving")
            click("#moving")
        }
        expectThat(result.htmlDocument { findSingle("output").text }).isEqualTo("started settled")
    }

    @ParameterizedTest
    @ValueSource(strings = ["#coveredInside", "#coveredOutside"])
    fun chromiumRejectsCoveredShadowControls(selector: String) {
        expectThrows<BrowserFailure> { components { click(selector) } }
            .message.isNotNull().contains("outside its clickable area")
    }

    @ParameterizedTest
    @ValueSource(strings = ["#closed", "#missing"])
    fun chromiumBoundsSearchForClosedOrMissingControls(selector: String) {
        NativeBrowserFixture().use { fixture ->
            val request = BrowserRequest(fixture.url + "/components", timeout = 2.seconds)
            request.actions { waitFor(selector) }
            expectThrows<BrowserTimeout> { chromium().render(request) }
            expectThat(fixture.opened.isCompleted)
                .describedAs("Chromium reached the component fixture before timing out")
                .isTrue()
        }
    }

    @Test
    fun chromiumStopsWaitingForDelayedMotionAtTheRequestDeadline() {
        NativeBrowserFixture().use { fixture ->
            val request = BrowserRequest(fixture.url + "/components", timeout = 2.seconds)
            request.actions {
                waitFor("#query")
                javascript("document.querySelector('#start').dataset.delay = '30000'")
                click("#start")
                waitFor("#moving")
                javascript("fetch('/motion-started')")
                click("#moving")
            }
            expectThrows<BrowserTimeout> { chromium().render(request) }
            expectThat(fixture.motionStarted.isCompleted)
                .describedAs("The button was animated before the click timed out")
                .isTrue()
        }
    }

    @Test
    suspend fun chromiumClicksAStationaryControlWithDecorativeAndPausedAnimations() {
        val result = components {
            waitFor("#query")
            javascript(
                """
                const button = document.querySelector('.choice');
                button.animate({opacity: [0.8, 1]}, 30000);
                button.animate({transform: ['none', 'translateX(60px)']}, 30000).pause();
                """.trimIndent(),
            )
            click(".choice")
        }
        expectThat(result.htmlDocument { findSingle("output").text }).isEqualTo("document")
    }

    @Test
    suspend fun chromiumWaitsForLiveShadowConditionsWithoutWritingPageMarkers() {
        NativeBrowserFixture().use { site ->
            val plan = BrowserRequest(site.url + "/components", timeout = 8.seconds).plan {
                waitForCount(".choice", 4)
                waitForCount("#closed", 0)
                waitForVisible("#query")
                waitForHidden("#missing")
                waitForText("#apply", "ply", partial = true)
                waitForText("output", "")
                javascript("document.querySelector('output').style.visibility = 'hidden'")
                waitForHidden("output")
                javascript("""
                    const target = document.querySelector("output");
                    setTimeout(() => {
                        target.textContent = " Price 499 ";
                        target.setAttribute("data-price", "");
                        target.style.visibility = "visible";
                    }, 300);
                """.trimIndent())
                waitForAttribute("output", "data-price", "")
                waitForText("output", " Price 499 ")
                waitForVisible("output")
            }
            chromium().render(plan).htmlDocument {
                expectThat(findSingle("output").text).isEqualTo("Price 499")
                expectThat(findFirstOrNull("#query") { text }).isNull()
            }
        }
    }

    @Test
    suspend fun chromiumChecksTheDestinationAfterAFullNavigation() {
        NativeBrowserFixture().use { site ->
            val plan = BrowserRequest(site.url + "/form", timeout = 8.seconds).plan {
                fill("input", "Test")
                click("button")
                waitForHidden("input")
                waitForText("#result", "Kotlin browser")
                waitForAttribute("iframe", "src", "frame", partial = true)
            }
            val result = chromium().render(plan)
            expectThat(result.url).isEqualTo(site.url + "/result?q=Test")
        }
    }

    @ParameterizedTest
    @ValueSource(ints = [204, 205])
    suspend fun chromiumKeepsWaitingOnTheCurrentPageAfterANoContentSubmit(status: Int) {
        NativeBrowserFixture(noContentStatus = status).use { site ->
            val plan = BrowserRequest(site.url + "/form", timeout = 4.seconds).plan {
                javascript("""
                    const form = document.querySelector("form");
                    form.action = "/no-content";
                    form.onsubmit = () => setTimeout(() => {
                        document.querySelector('button').textContent = 'Saved';
                    }, 200);
                """.trimIndent())
                click("button")
                waitForText("button", "Saved")
            }
            val result = chromium().render(plan)
            expectThat(result.url).isEqualTo(site.url + "/form")
            val active = checkNotNull(result.navigation)
            expectThat(active.status).isEqualTo(200)
            expectThat(active.cookiesFor(result.url).map { it.name }.toSet()).isEqualTo(setOf("initial", "visit"))
            expectThat(site.noContentRequests.get()).isEqualTo(1)
        }
    }

    @Test
    fun chromiumConditionFailuresNeverIncludeTheSelectorOrExpectedValue() {
        NativeBrowserFixture().use { site ->
            val backend = chromium()
            val request = BrowserRequest(site.url + "/components", timeout = 3.seconds)
            val invalid = request.plan { waitForText("[!private]", "sensitive") }
            expectThrows<BrowserFailure> { backend.render(invalid) }
                .message.isNotNull().isEqualTo("CDP could not evaluate step 1 (condition.text@1)")
            val missing = request.plan {
                waitFor("#query")
                waitForAttribute("#private", "data-private", "sensitive")
            }
            expectThrows<BrowserTimeout> { backend.render(missing) }
                .message.isNotNull().isEqualTo("CDP timed out at step 2 (condition.attribute@1)")
        }
    }

    @Test
    fun chromiumReportsAnInvalidSelectorInsteadOfWaiting() {
        expectThrows<BrowserFailure> { components { waitFor("[") } }
            .message.isNotNull().contains("selector")
    }

    private suspend fun components(steps: BrowserActions.() -> Unit) = NativeBrowserFixture().use { fixture ->
        val request = BrowserRequest(fixture.url + "/components", timeout = 10.seconds).apply { actions(steps) }
        chromium().render(request)
    }

    @Test
    fun chromiumDoesNotRetryRejectedProxyCredentials(): Unit = ProxyFixture("user", "secret").use { fixture ->
        val request = BrowserRequest(fixture.url + "/page", timeout = 15.seconds).apply {
            proxy {
                host = fixture.host
                port = fixture.port
                username = fixture.username
                password = "wrong"
            }
        }
        expectThrows<BrowserFailure> { backend("cdp").render(request) }
        val attempts = fixture.proxyRequests.count { it.path == "/page" && "proxy-authorization" in it.headers }
        expectThat(attempts).isEqualTo(1)
        expectThat(fixture.originRequests.isEmpty()).isTrue()
    }

    @ParameterizedTest
    @ValueSource(strings = ["cdp", "lightpanda"])
    suspend fun submitsByClick(name: String) {
        NativeBrowserChecks(backend(name)).checkForm { click("button") }
    }

    @ParameterizedTest
    @ValueSource(strings = ["cdp", "lightpanda"])
    suspend fun submitsByEnter(name: String) {
        NativeBrowserChecks(backend(name)).checkForm { press(Key.Enter) }
    }

    @ParameterizedTest
    @ValueSource(strings = ["cdp", "lightpanda"])
    fun boundsAStalledJavaScriptAction(name: String) {
        NativeBrowserChecks(backend(name)).checkJavaScriptTimeout()
    }

    @ParameterizedTest
    @ValueSource(strings = ["cdp", "lightpanda"])
    suspend fun reapsBrowserProcessesOnCancellation(name: String) {
        NativeBrowserChecks(backend(name)).checkCancellation()
    }

    @Test
    suspend fun chromiumStopsAPendingConditionWhenCancelled() {
        NativeBrowserChecks(chromium()).checkCancellation(condition = true)
    }

    private fun backend(name: String): BrowserBackend = when (name) {
        "cdp" -> chromium()
        "lightpanda" -> LightpandaBackend(System.getenv("SKRAPE_LIGHTPANDA")?.let(Path::of))
        else -> error("Unknown backend $name")
    }
}

internal class NativeBrowserChecks(private val backend: BrowserBackend) {
    suspend fun checkFinalResponse(expected: BrowserSupport): Unit = NativeBrowserFixture().use { fixture ->
        expectThat(backend.capabilities().navigation).isEqualTo(NavigationCapabilities(expected))
        (val url, val navigation) = backend.render(BrowserRequest(fixture.url + "/start", timeout = 15.seconds))
        expectThat(url).isEqualTo(fixture.url + "/form")
        checkNotNull(navigation)
        expectThat(navigation.responseUrl).isEqualTo(url)
        expectThat(navigation.status).isEqualTo(200)
        expectThat(navigation.headers.count { it.first.equals("Set-Cookie", ignoreCase = true) }).isEqualTo(2)
        expectThat(navigation.cookiesFor(url).map { it.name }.toSet()).isEqualTo(setOf("initial", "visit"))
    }

    suspend fun checkForm(submit: BrowserActions.() -> Unit): Unit = NativeBrowserFixture().use { fixture ->
        skrape(backend) {
            request {
                url = fixture.url + "/start"
                timeout = 15.seconds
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
                if (backend is CdpBackend) {
                    val http = checkNotNull(navigation)
                    expectThat(http.responseUrl).isEqualTo(url)
                    expectThat(http.status).isEqualTo(418)
                    expectThat(http.headers.count { it.first.equals("Set-Cookie", ignoreCase = true) }).isEqualTo(2)
                    expectThat(http.cookiesFor(url).map { it.name }.toSet()).isEqualTo(setOf("sent", "accepted"))
                } else {
                    expectThat(navigation).isNull()
                }
            }
        }
    }

    fun checkJavaScriptTimeout(): Unit = NativeBrowserFixture().use { fixture ->
        expectThrows<BrowserTimeout> {
            val request = BrowserRequest(fixture.url + "/form", timeout = 5.seconds)
            request.actions {
                javascript("""
                    const started = new XMLHttpRequest();
                    started.open('GET', '/before-stall', false);
                    started.send();
                    while (true) {}
                """.trimIndent())
            }
            backend.render(request)
        }
        expectThat(fixture.startedScript.isCompleted)
            .describedAs("The browser reached the JavaScript action before timing out")
            .isTrue()
    }

    suspend fun checkCancellation(condition: Boolean = false): Unit = NativeBrowserFixture().use { fixture ->
        coroutineScope {
            val initial = childProcesses().map(ProcessHandle::pid).toSet()
            val request = BrowserRequest(fixture.url + "/form", timeout = 20.seconds)
            val job = launch {
                if (condition) {
                    backend.render(request.plan {
                        javascript("""
                            Object.defineProperty(document.querySelector('button'), 'textContent', {
                                get() { fetch('/before-stall'); return 'old' }
                            });
                        """.trimIndent())
                        waitForText("button", "new")
                    })
                } else {
                    request.actions { waitFor("#ready"); waitFor("#never") }
                    backend.render(request)
                }
            }
            withTimeout(12.seconds) {
                if (condition) fixture.startedScript.await() else fixture.opened.await()
            }
            val started = childProcesses().filter { it.pid() !in initial }
            expectThat(started).describedAs("Expected an active browser process").isNotEmpty()
            withTimeout(5.seconds) {
                job.cancelAndJoin()
                while (started.any(ProcessHandle::isAlive)) delay(25.milliseconds)
            }
            expectThat(job.isCancelled).isTrue()
        }
    }

    private fun childProcesses(): List<ProcessHandle> =
        ProcessHandle.current().descendants().use { it.toList() }
}

private fun chromium() = CdpBackend(Path.of(checkNotNull(System.getenv("SKRAPE_CHROMIUM")) {
    "Set SKRAPE_CHROMIUM for browser runtime tests"
}))

internal suspend fun BrowserBackend.checkProxyRouting(io: CoroutineDispatcher = Dispatchers.IO) {
    ProxyFixture().use { fixture ->
        val request = BrowserRequest(fixture.url + "/redirect", timeout = 15.seconds).apply {
            proxy = fixture.endpoint
            actions { waitFor("#ready") }
        }
        val page = coroutineScope {
            val direct = async { render(BrowserRequest(fixture.directUrl + "/result", timeout = 15.seconds)) }
            val proxied = render(request)
            expectThat(direct.await().navigation?.status).isEqualTo(200)
            proxied
        }
        expectThat(page.navigation?.status).isEqualTo(200)
        val paths = fixture.proxyRequests.map { it.path }
        expectThat("/result" in paths).isFalse()
        expectThat(paths.containsAll(listOf("/redirect", "/page", "/script.js", "/data"))).isTrue()
        if (capabilities().proxy.socks5) {
            val socks = request.copy(url = fixture.url + "/result", steps = emptyList()).apply {
                proxy = fixture.socksEndpoint
            }
            expectThat(render(socks).navigation?.status).isEqualTo(200)
            expectThat(fixture.proxyRequests.any { it.method == "SOCKS5" && it.path == "origin.test:80" }).isTrue()
        }
        // The fixture certificate is intentionally untrusted by the native runtimes.
        expectThrows<BrowserFailure> { render(request.copy(url = fixture.secureUrl + "/page", steps = emptyList())) }
        expectThat(fixture.proxyRequests.any { it.method == "CONNECT" }).isTrue()
        val unreachable = withContext(io) {
            ServerSocket(0).use { "http://127.0.0.1:${it.localPort}" }
        }
        val direct = request.copy(url = fixture.directUrl + "/ok", steps = emptyList()).apply { proxy = unreachable }
        expectThrows<BrowserFailure> { render(direct) }
        expectThat(fixture.originRequests.any { it.path == "/ok" }).isFalse()
    }
}

internal class NativeBrowserFixture(noContentStatus: Int = 204) : AutoCloseable {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    val url: String get() = "http://127.0.0.1:${server.address.port}"
    val motionStarted = CompletableDeferred<Unit>()
    val opened = CompletableDeferred<Unit>()
    val startedScript = CompletableDeferred<Unit>()
    val noContentRequests = AtomicInteger()

    init {
        server.createContext("/motion-started") {
            motionStarted.complete(Unit)
            it.reply(200, "ok")
        }
        server.createContext("/components") {
            it.reply(200, checkNotNull(javaClass.getResource("/cdp-components.html")).readText())
            opened.complete(Unit)
        }
        server.createContext("/start") { it.redirect("/form") }
        server.createContext("/before-stall") {
            startedScript.complete(Unit)
            it.reply(200, "ok")
        }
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
        server.createContext("/no-content") {
            noContentRequests.incrementAndGet()
            it.sendResponseHeaders(noContentStatus, -1)
            it.close()
        }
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
