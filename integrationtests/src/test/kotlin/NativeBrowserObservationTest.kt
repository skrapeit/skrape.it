import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import it.skrape.browser.BrowserNavigationKind
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.cdp.CdpBackend
import it.skrape.browser.evaluate
import it.skrape.browser.htmlDocument
import it.skrape.browser.plan
import it.skrape.browser.render
import java.net.InetSocketAddress
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode.SAME_THREAD
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.isEqualTo
import strikt.assertions.isTrue
import strikt.assertions.message

@Tag("native-browser-runtime")
@Execution(SAME_THREAD)
class NativeBrowserObservationTest {
    private val browser = CdpBackend(Path.of(checkNotNull(System.getenv("SKRAPE_CHROMIUM"))))

    @Test
    suspend fun observesSynchronousXhrOnMouseDownAndStillCompletesEachClickOnce() {
        ObservationSite().use { site ->
            val plan = site.request.plan {
                waitForResponse(click = "#fast", url = site.url + "/instant")
                waitForResponse("#fast", site.url + "/instant")
            }
            val snapshot = browser.render(plan)
            expectThat(snapshot.url).isEqualTo(site.request.url)
            expectThat(site.instant.get()).isEqualTo(2)
            expectThat(site.clicks.get()).isEqualTo(2)
        }
    }

    @Test
    suspend fun waitsForTheSecondPostWhileAPollRemainsOpenAndChecksTheRenderedValueSeparately() {
        ObservationSite().use { site ->
            val plan = site.request.plan {
                waitForResponse("#buy", site.url + "/purchase", method = "POST", status = 201)
                waitForText("output", "accepted")
            }
            coroutineScope {
                val render = async { browser.render(plan) }
                withTimeout(10.seconds) {
                    site.held.await()
                    site.secondPost.await()
                }
                site.accept.countDown()
                val snapshot = render.await()
                expectThat(snapshot.htmlDocument { findSingle("output").text }).isEqualTo("accepted")
                expectThat(snapshot.navigation?.status).isEqualTo(200)
            }
            expectThat(site.posts.get()).isEqualTo(2)
            expectThat(site.clicks.get()).isEqualTo(1)
        }
    }

    @Test
    fun ignoresAnOldResponseAndNewRequestsWithTheWrongQueryMethodStatusTypeOrFrame() {
        ObservationSite().use { site ->
            val request = site.request.copy(url = site.request.url + "?stale", timeout = 3.seconds)
            val plan = request.plan {
                waitFor("#compare")
                waitForResponse("#compare", site.url + "/prices?token=private")
            }
            expectThrows<BrowserTimeout> { browser.render(plan) }
                .message.isEqualTo("CDP timed out at step 2 (observe.response@1)")
            expectThat(site.prices.get()).isEqualTo(6)
            expectThat(site.finished.isCompleted).isTrue()
            expectThat(site.clicks.get()).isEqualTo(1)
        }
    }

    @Test
    suspend fun followsOneClickThroughTwoRedirectsToTheFinalDocument() {
        ObservationSite().use { site ->
            val receipt = site.url + "/receipt?order=42"
            val plan = site.request.plan { waitForNavigation(click = "#order", url = "$receipt#summary") }
            val snapshot = browser.render(plan)
            expectThat(snapshot.url).isEqualTo("$receipt#summary")
            expectThat(snapshot.navigation?.responseUrl).isEqualTo(receipt)
            expectThat(snapshot.navigation?.status).isEqualTo(201)
            expectThat(snapshot.htmlDocument { findSingle("output").text }).isEqualTo("order 42")
            expectThat(site.receipts.get()).isEqualTo(1)
            expectThat(site.clicks.get()).isEqualTo(1)
        }
    }

    @Test
    suspend fun observesAFetchStartedByTheRedirectDestinationDuringParsing() {
        ObservationSite().use { site ->
            val plan = site.request.copy(timeout = 4.seconds).plan {
                waitForResponse("#order", site.url + "/confirmation")
            }
            val result = browser.evaluate(plan, expression = "location.hash")
            expectThat(result.json).isEqualTo("\"#summary\"")
            expectThat(result.stepIndex).isEqualTo(1)
            expectThat(result.snapshot.url).isEqualTo("${site.url}/receipt?order=42#summary")
            expectThat(result.snapshot.navigation?.status).isEqualTo(201)
            expectThat(site.confirmations.get()).isEqualTo(1)
            expectThat(site.receipts.get()).isEqualTo(1)
            expectThat(site.clicks.get()).isEqualTo(1)
        }
    }

    @Test
    suspend fun followsAFragmentAndAHistoryReplacementInOneDocument() {
        ObservationSite().use { site ->
            val plan = site.request.plan {
                waitForNavigation("#fragment", site.request.url + "#details", BrowserNavigationKind.FRAGMENT)
                waitForNavigation("#route", site.url + "/items?page=2", BrowserNavigationKind.HISTORY)
            }
            val snapshot = browser.render(plan)
            expectThat(snapshot.url).isEqualTo(site.url + "/items?page=2")
            expectThat(site.clicks.get()).isEqualTo(2)
        }
    }

    @Test
    fun rejectsAChildDocumentAndHistoryChangeAtTheExpectedDocumentUrl() {
        ObservationSite().use { site ->
            val plan = site.request.copy(timeout = 3.seconds).plan {
                waitFor("#frame")
                waitForNavigation("#frame", site.url + "/receipt?order=42")
            }
            expectThrows<BrowserTimeout> { browser.render(plan) }
                .message.isEqualTo("CDP timed out at step 2 (observe.navigation@1)")
            expectThat(site.receipts.get()).isEqualTo(1)
            expectThat(site.finished.isCompleted).isTrue()
            expectThat(site.clicks.get()).isEqualTo(1)
        }
    }

    @ParameterizedTest
    @ValueSource(strings = ["#history", "#fragment"])
    fun distinguishesAFragmentFromPushStateEvenWhenBothWouldSetTheSameHash(selector: String) {
        ObservationSite().use { site ->
            val wrongKind = if (selector == "#history") {
                BrowserNavigationKind.FRAGMENT
            } else {
                BrowserNavigationKind.HISTORY
            }
            val plan = site.request.copy(timeout = 2.seconds).plan {
                waitForNavigation(selector, site.request.url + "#details", wrongKind)
            }
            expectThrows<BrowserTimeout> { browser.render(plan) }
                .message.isEqualTo("CDP timed out at step 1 (observe.navigation@1)")
            expectThat(site.clicks.get()).isEqualTo(1)
        }
    }

    @ParameterizedTest
    @ValueSource(strings = ["#open", "#pending"])
    suspend fun cancelsAPendingObservationWithoutRepeatingTheClick(selector: String) {
        ObservationSite().use { site ->
            val plan = site.request.copy(timeout = 30.seconds).plan {
                if (selector == "#open") waitForNavigation(selector, site.url + "/hold")
                else waitForResponse(selector, site.url + "/hold")
            }
            coroutineScope {
                val render = async { browser.render(plan) }
                withTimeout(10.seconds) { site.held.await() }
                withTimeout(5.seconds) { render.cancelAndJoin() }
                expectThat(render.isCancelled).isTrue()
            }
            expectThat(site.clicks.get()).isEqualTo(1)
        }
    }
}

private class ObservationSite : AutoCloseable {
    private val page = checkNotNull(javaClass.getResourceAsStream("/browser-observation.html")).use {
        it.readBytes().decodeToString()
    }
    private val workers = Executors.newFixedThreadPool(4)
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val pending = CountDownLatch(1)
    private val clicked = CountDownLatch(1)
    private val release = CountDownLatch(1)
    val url = "http://127.0.0.1:${server.address.port}"
    val request = BrowserRequest("$url/catalog", timeout = 15.seconds)
    val clicks = AtomicInteger()
    val instant = AtomicInteger()
    val posts = AtomicInteger()
    val prices = AtomicInteger()
    val receipts = AtomicInteger()
    val confirmations = AtomicInteger()
    val held = CompletableDeferred<Unit>()
    val secondPost = CompletableDeferred<Unit>()
    val finished = CompletableDeferred<Unit>()
    val accept = CountDownLatch(1)

    init {
        server.executor = workers
        server.createContext("/catalog") { it.reply(page) }
        server.createContext("/clicked") {
            clicks.incrementAndGet()
            clicked.countDown()
            it.reply("clicked")
        }
        server.createContext("/instant") { it.reply(instant.incrementAndGet().toString()) }
        server.createContext("/hold") {
            held.complete(Unit)
            release.await(35, TimeUnit.SECONDS)
            it.close()
        }
        server.createContext("/purchase", ::purchase)
        server.createContext("/prices", ::price)
        server.createContext("/ready") {
            pending.await(10, TimeUnit.SECONDS)
            it.reply("ready")
        }
        server.createContext("/child") {
            it.reply("<script>fetch('/prices?token=private').then(() => fetch('/finished'))</script>")
        }
        server.createContext("/finished") {
            finished.complete(Unit)
            it.reply("done")
        }
        server.createContext("/start") { it.redirect("/hop", 302) }
        server.createContext("/hop") { it.redirect("/receipt?order=42#summary", 307) }
        server.createContext("/receipt") {
            receipts.incrementAndGet()
            it.reply("""
                <output>order 42</output>
                <script>
                    if (top !== self) parent.previewReady();
                    else fetch('/confirmation');
                </script>
            """.trimIndent(), 201)
        }
        server.createContext("/confirmation") {
            confirmations.incrementAndGet()
            it.reply("confirmed")
        }
        server.start()
    }

    private fun purchase(exchange: HttpExchange) {
        if (posts.incrementAndGet() == 1) {
            exchange.reply("pending", 202)
        } else {
            secondPost.complete(Unit)
            accept.await(15, TimeUnit.SECONDS)
            exchange.reply("accepted", 201)
        }
    }

    private fun price(exchange: HttpExchange) {
        prices.incrementAndGet()
        when (exchange.requestHeaders.getFirst("X-Case")) {
            "old" -> {
                pending.countDown()
                clicked.await(10, TimeUnit.SECONDS)
                exchange.reply("old")
            }
            "wrong-status" -> exchange.reply("changed", 409)
            else -> exchange.reply("other")
        }
    }

    private fun HttpExchange.reply(body: String, status: Int = 200) {
        val bytes = body.encodeToByteArray()
        responseHeaders.add("Content-Type", "text/html; charset=utf-8")
        responseHeaders.add("Cache-Control", "no-store")
        responseHeaders.add("X-Secret", "private-value")
        sendResponseHeaders(status, bytes.size.toLong())
        responseBody.use { it.write(bytes) }
    }

    private fun HttpExchange.redirect(location: String, status: Int) {
        responseHeaders.add("Location", location)
        sendResponseHeaders(status, -1)
        close()
    }

    override fun close() {
        release.countDown()
        clicked.countDown()
        pending.countDown()
        accept.countDown()
        server.stop(0)
        workers.shutdownNow()
    }
}
