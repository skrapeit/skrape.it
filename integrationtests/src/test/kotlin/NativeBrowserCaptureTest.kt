import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.cdp.CaptureFormat
import it.skrape.browser.cdp.CdpBackend
import it.skrape.browser.cdp.capture
import it.skrape.browser.htmlDocument
import it.skrape.browser.plan
import java.net.InetSocketAddress
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.imageio.ImageIO
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
import strikt.assertions.isEqualTo
import strikt.assertions.isNotNull
import strikt.assertions.isTrue
import strikt.assertions.message

@Tag("native-browser-runtime")
@Execution(SAME_THREAD)
class NativeBrowserCaptureTest : BrowserCaptureContract() {
    override val browser = CdpBackend(Path.of(checkNotNull(System.getenv("SKRAPE_CHROMIUM"))))

    @Test
    fun refusesAPrintThatChangesTheSelectedHtml() {
        Invoice().use { site ->
            val plan = site.request.plan {
                javascript("addEventListener('beforeprint', () => document.body.id = 'changed')")
            }
            expectThrows<BrowserFailure> { browser.capture(plan, CaptureFormat.PDF) }
                .message.isNotNull().contains("document changed")
            expectThat(site.visits.get()).isEqualTo(1)
        }
    }

    @Test
    suspend fun cancelsPrintingAndStopsTheBrowserWithoutWaitingForTheBlockedPage() {
        Invoice().use { site ->
            val plan = site.request.plan {
                javascript("""
                    addEventListener('beforeprint', () => {
                        const request = new XMLHttpRequest();
                        request.open('GET', '/pause', false);
                        request.send();
                    });
                """.trimIndent())
            }
            coroutineScope {
                val job = launch { browser.capture(plan, CaptureFormat.PDF) }
                withTimeout(10.seconds) { site.paused.await() }
                withTimeout(5.seconds) { job.cancelAndJoin() }
                expectThat(job.isCancelled).isTrue()
            }
            expectThat(site.visits.get()).isEqualTo(1)
        }
    }
}

@Tag("blood-browser-runtime")
@Execution(SAME_THREAD)
class BloodBrowserCaptureTest : BrowserCaptureContract() {
    override val browser = CdpBackend.blood(Path.of(checkNotNull(System.getenv("SKRAPE_BLOOD"))))
}

abstract class BrowserCaptureContract {
    protected abstract val browser: CdpBackend

    @ParameterizedTest
    @EnumSource(CaptureFormat::class)
    suspend fun givesTheHtmlAndArtifactTheSameUniqueMarkerAfterOnePurchase(format: CaptureFormat) {
        Invoice().use { site ->
            val result = browser.capture(site.buy(), format, viewportWidth = 480, viewportHeight = 320)
            expectThat(result.format).isEqualTo(format)
            val marker = result.snapshot.htmlDocument { findSingle("#invoice").text }
            expectThat(marker).isEqualTo(site.marker)
            when (format) {
                CaptureFormat.PNG -> {
                    @Suppress("InjectDispatcher")
                    val image = withContext(Dispatchers.IO) {
                        checkNotNull(ImageIO.read(result.bytes.inputStream()))
                    }
                    expectThat(image.width to image.height).isEqualTo(480 to 320)
                    expectThat(image.getRGB(20, 20) and 0xffffff).isEqualTo(marker.toInt(16))
                }
                CaptureFormat.PDF -> {
                    // This is the clickable link in the printed invoice. CDP engines use
                    // either a literal PDF string or a hexadecimal string for the URI.
                    val pdf = result.bytes.decodeToString()
                    val uri = "https://invoice.test/id/$marker"
                    val hex = uri.encodeToByteArray().toHexString().uppercase()
                    expectThat("/URI ($uri)" in pdf || "/URI <$hex>" in pdf).isTrue()
                    expectThat(Regex("""/Type\s*/Page\b""").findAll(pdf).count() >= 2).isTrue()
                }
            }
            site.expectOnePurchase()
        }
    }

    @ParameterizedTest
    @EnumSource(CaptureFormat::class)
    fun neverRetriesAfterTheRequestedFileExceedsItsLimit(format: CaptureFormat) {
        Invoice().use { site ->
            expectThrows<BrowserFailure> { browser.capture(site.buy(), format, maxBytes = 16) }
                .message.isNotNull().contains("byte limit")
            site.expectOnePurchase()
        }
    }

    @Test
    fun rejectsAnOversizedPrintDocument() {
        Invoice().use { site ->
            val plan = site.request.plan { javascript("document.body.style.height = '100000px'") }
            expectThrows<BrowserFailure> { browser.capture(plan, CaptureFormat.PDF) }
                .message.isNotNull().contains("page size")
            expectThat(site.visits.get()).isEqualTo(1)
        }
    }

    @Test
    suspend fun cancelsBeforeTheOutputWithoutReopeningThePage() {
        Invoice().use { site ->
            val plan = site.request.plan {
                javascript("fetch('/pause')")
                waitForText("#invoice", "never")
            }
            coroutineScope {
                val job = launch { browser.capture(plan, CaptureFormat.PNG) }
                withTimeout(10.seconds) { site.paused.await() }
                withTimeout(5.seconds) { job.cancelAndJoin() }
                expectThat(job.isCancelled).isTrue()
            }
            expectThat(site.visits.get()).isEqualTo(1)
        }
    }

    @Test
    fun neverIncludesPageExceptionsInCaptureDiagnostics() {
        Invoice().use { site ->
            val plan = site.request.plan { javascript("throw Error('private')") }
            expectThrows<BrowserFailure> { browser.capture(plan, CaptureFormat.PNG) }
                .message.isNotNull().isEqualTo("CDP capture failed")
        }
    }
}

private class Invoice : AutoCloseable {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    val request = BrowserRequest("http://127.0.0.1:${server.address.port}/shop", timeout = 20.seconds)
    val marker = UUID.randomUUID().toString().take(6)
    val visits = AtomicInteger()
    private val purchases = AtomicInteger()
    val paused = CompletableDeferred<Unit>()
    private val released = CountDownLatch(1)

    init {
        server.createContext("/shop") {
            visits.incrementAndGet()
            it.send("text/html", SHOP)
        }
        server.createContext("/buy") {
            purchases.incrementAndGet()
            it.send("text/plain", marker)
        }
        server.createContext("/pause") {
            paused.complete(Unit)
            released.await(20, TimeUnit.SECONDS)
            it.close()
        }
        server.start()
    }

    fun buy() = request.plan {
        click("#buy")
        waitForText("#invoice", marker)
    }

    fun expectOnePurchase() {
        expectThat(visits.get()).isEqualTo(1)
        expectThat(purchases.get()).isEqualTo(1)
    }

    override fun close() {
        released.countDown()
        server.stop(0)
    }
}

private fun HttpExchange.send(type: String, text: String) {
    val bytes = text.encodeToByteArray()
    responseHeaders.add("Content-Type", type)
    sendResponseHeaders(200, bytes.size.toLong())
    responseBody.use { it.write(bytes) }
}

private const val SHOP = """
    <!doctype html>
    <body style="margin:0">
    <div style="width:64px;height:64px" id="stamp"></div>
    <button id="buy">Buy</button>
    <div style="height:1400px"></div>
    <a id="invoice">pending</a>
    <script>
        document.querySelector('#buy').onclick = async () => {
            const marker = await (await fetch('/buy')).text();
            document.querySelector('#stamp').style.backgroundColor = '#' + marker;
            const invoice = document.querySelector('#invoice');
            invoice.href = 'https://invoice.test/id/' + marker;
            invoice.textContent = marker;
        };
    </script>
"""
