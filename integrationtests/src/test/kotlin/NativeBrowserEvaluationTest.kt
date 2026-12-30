import com.sun.net.httpserver.HttpServer
import it.skrape.browser.BrowserEvaluationException
import it.skrape.browser.BrowserEvaluationException.Reason
import it.skrape.browser.BrowserExpression
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.UnsupportedBrowserOption
import it.skrape.browser.cdp.CdpBackend
import it.skrape.browser.evaluate
import it.skrape.browser.htmlDocument
import it.skrape.browser.plan
import it.skrape.browser.remote.RemotePlanBackend
import it.skrape.browser.remote.RemotePlanRenderer
import java.net.InetSocketAddress
import java.nio.file.Path
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode.SAME_THREAD
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.contains
import strikt.assertions.isNotNull
import strikt.assertions.isEqualTo
import strikt.assertions.isFalse
import strikt.assertions.isTrue
import strikt.assertions.message

@Tag("native-browser-runtime")
@Execution(SAME_THREAD)
class NativeBrowserEvaluationTest {
    private val browser get() = CdpBackend(Path.of(checkNotNull(System.getenv("SKRAPE_CHROMIUM"))))

    @Test
    suspend fun waitsForTheVariantAndReadsAnOpenShadowValueExactlyOnce() {
        NativeBrowserFixture().use { site ->
            val plan = BrowserRequest(site.url + "/form", timeout = 8.seconds).plan {
                javascript("""
                    const host = document.createElement('section');
                    document.body.appendChild(host);
                    const root = host.attachShadow({mode:'open'});
                    root.innerHTML = '<strong>489</strong>';
                    document.querySelector('button').onclick = event => {
                        event.preventDefault();
                        document.title += 'click';
                        setTimeout(() => {
                            root.querySelector('strong').textContent = '499';
                            window.variant = {sku:'large'};
                        }, 300);
                    };
                    return 'discarded';
                """.trimIndent())
                click("button")
            }
            val result = browser.evaluate(
                plan,
                expression = """
                    (() => {
                        document.title += ':read';
                        const price = document.querySelector('section').shadowRoot.querySelector('strong').textContent;
                        return Promise.resolve({sku: window.variant.sku, price: price});
                    })()
                """.trimIndent(),
                waitUntil = "Promise.resolve(window.variant?.sku === 'large')",
            )
            repeat(2) {
                expectThat(result.json).isEqualTo("""{"sku":"large","price":"499"}""")
                expectThat(result.snapshot.htmlDocument { findSingle("title").text }).isEqualTo("click:read")
            }
            expectThat(result.stepIndex).isEqualTo(3)
            expectThat(result.snapshot.url).isEqualTo(site.url + "/form")
            expectThat(result.snapshot.html.contains("499")).isFalse()
        }
    }

    @Test
    suspend fun readsTheDestinationOfAFormThroughAnAuthenticatedResultEndpoint() {
        NativeBrowserFixture().use { site ->
            val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            val plan = BrowserRequest(site.url + "/form", timeout = 8.seconds).plan {
                fill("input", "Test")
                click("button")
                waitForText("#result", "Kotlin browser")
            }
            val handler = RemotePlanRenderer(
                backend = browser,
                evaluation = BrowserExpression("document.querySelector('#result').textContent"),
                bearerToken = "fixture",
                allowPlan = { it.request.url == plan.request.url && it.operations.size == 3 },
            )
            server.createContext("/result", handler)
            server.start()
            try {
                val endpoint = "http://127.0.0.1:${server.address.port}/result"
                val result = RemotePlanBackend(endpoint, "fixture").readResult(plan)
                expectThat(result.json).isEqualTo("\"Kotlin browser\"")
                expectThat(result.snapshot.url).isEqualTo(site.url + "/result?q=Test")
                expectThat(result.snapshot.navigation?.status).isEqualTo(418)
            } finally {
                server.stop(0)
            }
        }
    }

    @Test
    suspend fun distinguishesNullAndAllowsSharedReferencesAndByteAndDepthBoundaries() {
        NativeBrowserFixture().use { site ->
            val plan = BrowserRequest(site.url + "/form").plan {}
            expectThat(browser.evaluate(plan, "null").json).isEqualTo("null")
            val shared = "(() => { const item = {x: 2}; return [item, item] })()"
            expectThat(browser.evaluate(plan, shared).json).isEqualTo("""[{"x":2},{"x":2}]""")
            val expression = "'ü'.repeat(32767)"
            expectThat(browser.evaluate(plan, expression).json.encodeToByteArray().size).isEqualTo(65536)
            val nested = "Array.from({length:16}).reduce(x => [x],0)"
            expectThat(browser.evaluate(plan, nested).json).isEqualTo("[".repeat(16) + "0" + "]".repeat(16))
        }
    }

    @ParameterizedTest
    @EnumSource(Reason::class)
    fun reportsOnlyTheFailureKindAndPosition(reason: Reason) {
        NativeBrowserFixture().use { site ->
            val plan = BrowserRequest(site.url + "/form").plan { waitFor("button") }
            val source = when (reason) {
                Reason.SCRIPT -> "Promise.reject(new Error('secret result'))"
                Reason.UNDEFINED -> "void 0"
                Reason.NOT_JSON -> "({secret: 12n})"
                Reason.CYCLE -> "(() => { const x = {}; x.secret = x; return x })()"
                Reason.DEPTH_LIMIT -> "Array.from({length:17}).reduce(x => [x],0)"
                Reason.BYTE_LIMIT -> "'ü'.repeat(32768)"
                Reason.INVALID_PREDICATE -> "null"
                Reason.NAVIGATION -> "new Promise(() => { location.href = '/result' })"
            }
            val failure = expectThrows<BrowserEvaluationException> {
                val predicate = if (reason == Reason.INVALID_PREDICATE) "'secret'" else null
                browser.evaluate(plan, "/* secret source */ $source", waitUntil = predicate)
            }
            failure.get { this.reason }.isEqualTo(reason)
            failure.get { stepIndex }.isEqualTo(1)
            failure.get { stackTraceToString().contains("secret") }.isFalse()
        }
    }

    @Test
    suspend fun preservesWhitespaceInsideMultilineExpressions() {
        NativeBrowserFixture().use { site ->
            val text = "`A\n    B`"
            val result = browser.evaluate(
                BrowserRequest(site.url + "/form", timeout = 3.seconds).plan {},
                expression = text,
                waitUntil = "$text === 'A\\n    B'",
            )
            expectThat(result.json).isEqualTo(""""A\n    B"""")
        }
    }

    @Test
    fun refusesBrokenPageSerializersWithoutLeakingTheirOutput() {
        NativeBrowserFixture().use { site ->
            val tooDeep = "[".repeat(17) + "0" + "]".repeat(17)
            for (replacement in listOf(
                "JSON.stringify = () => 'private invalid'",
                "JSON.stringify = () => '$tooDeep'",
                "Array.prototype.join = () => null",
                "Array.prototype.join = () => ({private: 1})",
            )) {
                val plan = BrowserRequest(site.url + "/form").plan { javascript(replacement) }
                val failure = expectThrows<BrowserEvaluationException> { browser.evaluate(plan, "1") }
                failure.get { this.reason }.isEqualTo(Reason.NOT_JSON)
                failure.get { stackTraceToString().contains("private") }.isFalse()
            }
        }
    }

    @Test
    fun rejectsInvalidSyntaxAndSilentJsonCoercions() {
        NativeBrowserFixture().use { site ->
            val plan = BrowserRequest(site.url + "/form").plan {}
            for (expression in listOf("private invalid", "({v: undefined})", "NaN", "[,2]", "new Date()")) {
                expectThrows<BrowserEvaluationException> { browser.evaluate(plan, expression) }
                    .get { stackTraceToString().contains("private invalid") }.isFalse()
            }
        }
    }

    @Test
    fun aPendingPromiseAndAnUnmetPredicateShareTheRequestDeadline() {
        NativeBrowserFixture().use { site ->
            val plan = BrowserRequest(site.url + "/form", timeout = 2.seconds).plan { waitFor("button") }
            expectThrows<BrowserTimeout> { browser.evaluate(plan, "new Promise(() => {})") }
                .message.isEqualTo("Browser evaluation timed out at step 2")
            expectThrows<BrowserTimeout> { browser.evaluate(plan, "'secret'", waitUntil = "false") }
                .message.isEqualTo("Browser evaluation timed out at step 2")
        }
    }

    @Test
    suspend fun cancelsAPendingReadWithoutWaitingForTheFullBudget() {
        NativeBrowserFixture().use { site ->
            val plan = BrowserRequest(site.url + "/form", timeout = 25.seconds).plan {}
            coroutineScope {
                val task = launch {
                    browser.evaluate(plan, "new Promise(() => { fetch('/before-stall') })")
                }
                withTimeout(10.seconds) { site.startedScript.await() }
                withTimeout(5.seconds) { task.cancelAndJoin() }
                expectThat(task.isCancelled).isTrue()
            }
        }
    }

    @Test
    fun rejectsUnqualifiedBloodBeforeAnyAction() {
        val plan = BrowserRequest("https://example.test/").plan { click("button") }
        val blood = CdpBackend.blood(Path.of("missing-browser"))
        expectThrows<UnsupportedBrowserOption> { blood.evaluate(plan, "'secret'") }
            .message.isNotNull().contains("JSON evaluation")
    }
}
