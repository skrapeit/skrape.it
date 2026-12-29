import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.cdp.BrowserFile
import it.skrape.browser.cdp.BrowserUpload
import it.skrape.browser.cdp.CdpBackend
import it.skrape.browser.cdp.DownloadTarget
import it.skrape.browser.cdp.download
import it.skrape.browser.htmlDocument
import it.skrape.browser.plan
import java.net.InetSocketAddress
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration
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
import strikt.assertions.contains
import strikt.assertions.isEqualTo
import strikt.assertions.isTrue
import strikt.assertions.message

@Tag("native-browser-runtime")
@Execution(SAME_THREAD)
class NativeBrowserFilesTest {
    private val browser = CdpBackend(Path.of(checkNotNull(System.getenv("SKRAPE_CHROMIUM"))))

    @Test
    suspend fun submitsTheApprovedBytesOnceAndUsesOnlyTheCallersReceiptName() {
        ReceiptShop().use { site ->
            val upload = BrowserUpload("#orders", listOf(
                BrowserFile("one.csv", "first,1".encodeToByteArray()),
                BrowserFile("two.csv", "second,2".encodeToByteArray()),
            ))
            val result = browser.download(
                plan = site.plan(), click = "#send", upload = upload,
                target = DownloadTarget(site.url + "/receipt", "approved.bin", maxBytes = site.body.size),
            )
            expectThat(site.requests.get()).isEqualTo(1)
            expectThat(site.method).isEqualTo("POST")
            expectThat(site.submission)
                .contains("filename=\"one.csv\"").contains("first,1")
                .contains("filename=\"two.csv\"").contains("second,2")
            expectThat(result.snapshot.htmlDocument { findSingle("output").text }).isEqualTo("2")
            expectThat(result.file.name).isEqualTo("approved.bin")
            expectThat(result.file.bytes.contentEquals(site.body)).isTrue()
        }
    }

    @Test
    suspend fun capturesAnOrdinaryAttachmentLink() {
        ReceiptShop().use { site ->
            val result = browser.download(site.plan(), "#get", site.target())
            expectThat(result.file.bytes.contentEquals(site.body)).isTrue()
            expectThat(site.method).isEqualTo("GET")
            expectThat(site.requests.get()).isEqualTo(1)
        }
    }

    @Test
    fun rejectsAnAutomaticFormSubmissionBeforeTheExplicitClick() {
        ReceiptShop("auto").use { site ->
            val upload = BrowserUpload("#orders", listOf(BrowserFile("one.csv", byteArrayOf(1))))
            expectThrows<BrowserFailure> { browser.download(site.plan(), "#send", site.target(), upload) }
            expectThat(site.requests.get()).isEqualTo(0)
        }
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "new-tab", "base-target", "disabled", "renamed", "replaced", "deferred", "retarget", "submit", "swapped",
        ],
    )
    fun rejectsUnsafeControlsBeforeSubmission(mode: String) {
        ReceiptShop(mode).use { site ->
            val file = BrowserFile("one.csv", byteArrayOf(1))
            val upload = if (mode == "new-tab") null else BrowserUpload("#orders", listOf(file))
            val click = if (upload == null) "#get" else "#send"
            expectThrows<BrowserFailure> { browser.download(site.plan(3.seconds), click, site.target(), upload) }
            expectThat(site.requests.get()).isEqualTo(0)
        }
    }

    @Test
    fun refusesAnUploadWhenTheFormDoesNotMatchTheTarget() {
        ReceiptShop().use { site ->
            val upload = BrowserUpload("#orders", listOf(BrowserFile("private.csv", byteArrayOf(1))))
            val target = DownloadTarget(site.url + "/other", "private.bin")
            expectThrows<BrowserFailure> { browser.download(site.plan(), "#send", target, upload) }
                .message.isEqualTo("Chromium file transfer failed")
            expectThat(site.requests.get()).isEqualTo(0)
        }
    }

    @Test
    fun doesNotRepeatTheSubmissionWhenTheReceiptIsInterrupted() {
        ReceiptShop("truncated").use { site ->
            val upload = BrowserUpload("#orders", listOf(BrowserFile("one.csv", byteArrayOf(1))))
            expectThrows<BrowserFailure> { browser.download(site.plan(), "#send", site.target(), upload) }
            expectThat(site.method).isEqualTo("POST")
            expectThat(site.requests.get()).isEqualTo(1)
        }
    }

    @Test
    fun rejectsAnotherTargetBeforeSendingTheRequest() {
        ReceiptShop().use { site ->
            expectThrows<BrowserFailure> {
                browser.download(site.plan(), "#get", DownloadTarget(site.url + "/other", "order.bin"))
            }
            expectThat(site.requests.get()).isEqualTo(0)
        }
    }

    @ParameterizedTest
    @ValueSource(strings = ["oversized", "truncated", "chunked", "inline", "redirect"])
    fun rejectsInvalidOrInterruptedTransfersWithoutRetry(mode: String) {
        ReceiptShop(mode).use { site ->
            val limit = if (mode == "oversized") 10 else site.body.size
            expectThrows<BrowserFailure> {
                browser.download(site.plan(), "#get", site.target(limit))
            }
            expectThat(site.requests.get()).isEqualTo(1)
        }
    }

    @Test
    fun theRenderBudgetIncludesReadingTheBody() {
        ReceiptShop("stall").use { site ->
            expectThrows<BrowserTimeout> {
                browser.download(site.plan(3.seconds), "#get", site.target())
            }
            expectThat(site.started.isCompleted).isTrue()
            expectThat(site.requests.get()).isEqualTo(1)
        }
    }

    @Test
    suspend fun cancellingAnIncompleteTransferReturnsNoReceipt() {
        ReceiptShop("stall").use { site ->
            coroutineScope {
                val transfer = async {
                    browser.download(site.plan(30.seconds), "#get", site.target())
                }
                withTimeout(10.seconds) { site.started.await() }
                withTimeout(5.seconds) { transfer.cancelAndJoin() }
                expectThat(transfer.isCancelled).isTrue()
                expectThat(site.requests.get()).isEqualTo(1)
            }
        }
    }
}

private class ReceiptShop(private val mode: String = "valid") : AutoCloseable {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val release = CountDownLatch(1)
    val url = "http://127.0.0.1:" + server.address.port
    val requests = AtomicInteger()
    val started = CompletableDeferred<Unit>()
    val body = ByteArray(78001) { it.toByte() }
    @Volatile var submission = ""
    @Volatile var method = ""

    init {
        server.createContext("/form") { exchange ->
            val onChange = when (mode) {
                "auto" -> "this.form.submit()"
                "disabled" -> "this.disabled = true"
                "deferred" -> "queueMicrotask(() => this.disabled = true)"
                "retarget" -> "queueMicrotask(() => this.form.target = '_blank')"
                "renamed" -> "this.name = 'other'"
                "replaced" -> "this.replaceWith(this.cloneNode())"
                "swapped" -> "const d = new DataTransfer(); d.items.add(new File(['x'], 'one.csv')); this.files=d.files"
                else -> "document.querySelector('output').textContent=this.files.length"
            }
            val onSubmit = if (mode == "submit") "document.querySelector('#orders').disabled = true" else ""
            val base = if (mode == "base-target") "<base target='_blank'>" else ""
            val linkTarget = if (mode == "new-tab") "target='_blank'" else ""
            val page = """
                $base
                <form action="/receipt" method="post" enctype="multipart/form-data" onsubmit="$onSubmit">
                    <input type="file" id="orders" name="orders" multiple onchange="$onChange">
                    <button id="send">Send</button>
                </form>
                <a id="get" href="/receipt" $linkTarget>Download</a>
                <output>0</output>
            """.trimIndent().encodeToByteArray()
            exchange.responseHeaders.add("Content-Type", "text/html")
            exchange.sendResponseHeaders(200, page.size.toLong())
            exchange.responseBody.use { it.write(page) }
        }
        server.createContext("/receipt") { exchange -> exchange.use(::respond) }
        server.createContext("/other") { exchange -> exchange.use(::respond) }
        server.start()
    }

    fun target(limit: Int = body.size) = DownloadTarget(url + "/receipt", "order.bin", maxBytes = limit)

    fun plan(timeout: Duration = 10.seconds) = BrowserRequest(url + "/form", timeout = timeout).plan {
        waitForVisible("#send")
    }

    private fun respond(exchange: HttpExchange) {
        requests.incrementAndGet()
        method = exchange.requestMethod
        submission = exchange.requestBody.readBytes().decodeToString()
        val disposition = if (mode == "inline") "inline" else "attachment"
        exchange.responseHeaders.apply {
            add("Content-Type", "application/octet-stream")
            add("Content-Disposition", disposition + "; filename=\"../../remote.bin\"")
            add("Connection", "close")
            if (mode == "redirect") add("Location", "/receipt")
        }
        val status = if (mode == "redirect") 302 else 200
        exchange.sendResponseHeaders(status, if (mode == "chunked") 0 else body.size.toLong())
        exchange.responseBody.write(body, 0, 1)
        exchange.responseBody.flush()
        started.complete(Unit)
        if (mode == "stall") release.await(45, TimeUnit.SECONDS)
        if (mode != "truncated") exchange.responseBody.write(body, 1, body.size - 1)
    }

    override fun close() {
        release.countDown()
        server.stop(0)
    }
}
