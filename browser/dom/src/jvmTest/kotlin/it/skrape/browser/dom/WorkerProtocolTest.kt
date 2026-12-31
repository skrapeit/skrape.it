package it.skrape.browser.dom

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserStep
import it.skrape.browser.protocol.WorkerWire
import it.skrape.fetcher.Request
import kotlinx.coroutines.test.runTest
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.isEqualTo
import kotlin.time.Duration.Companion.nanoseconds

class WorkerProtocolTest {
    private val offline = object : DocumentServices {
        override suspend fun resource(url: String): String? = null
        override fun cookies(): String = ""
        override fun setCookie(value: String) = error("Unexpected cookie")
    }

    private fun frames(vararg fields: String): ByteArray = ByteArrayOutputStream().also { bytes ->
        DataOutputStream(bytes).use { output ->
            fields.forEach { field ->
                val data = field.encodeToByteArray()
                output.writeInt(data.size)
                output.write(data)
            }
        }
    }.toByteArray()

    private suspend fun exchange(data: ByteArray, steps: List<BrowserStep> = emptyList()): RenderedDocument =
        jvmProtocol(ByteArrayInputStream(data), ByteArrayOutputStream())
            .exchange("https://example.test/", "", steps, offline)

    @Test
    fun acceptsOneBoundedProfileOnlyAfterTheIsolationHandshake() = runTest {
        val timings = WorkerTimings()
        val result = arrayOf("done", "0", "", "https://example.test/", "<p>done</p>", "")
        val sample = "v1 1 2 3 4 5"
        suspend fun read(vararg fields: String): RenderedDocument {
            val input = ByteArrayInputStream(frames(*fields))
            val pipe = jvmProtocol(input, ByteArrayOutputStream(), timings = timings)
            return pipe.exchange("https://example.test/", "", emptyList(), offline)
        }
        expectThrows<BrowserFailure> { exchange(frames(*result, sample)) }
        expectThrows<BrowserFailure> { read(*result, sample) }
        val invalid = listOf(
            "", "v2 1 2 3 4 5", "v1 1 2 3 4", "v1 1 2 3 4 -1", "v1 1 2 3 4 9223372036854775807",
            "v1 1 2 3 4 05", "v1 1 2 3 4 private", "x".repeat(WorkerWire.PROFILE_BYTES + 1),
        )
        for (frame in invalid) expectThrows<BrowserFailure> { read(WorkerWire.HANDSHAKE, *result, frame) }
        expectThat(timings.documents).isEqualTo(0)
        val page = read(WorkerWire.HANDSHAKE, *result, sample)
        expectThat(page.html).isEqualTo("<p>done</p>")
        expectThat(timings.documents).isEqualTo(1)
        expectThat(timings.initialization).isEqualTo(1.nanoseconds)
        expectThat(timings.parsing).isEqualTo(2.nanoseconds)
        expectThat(timings.scripting).isEqualTo(3.nanoseconds)
        expectThat(timings.serialization).isEqualTo(4.nanoseconds)
        expectThat(timings.parentWait).isEqualTo(5.nanoseconds)
        expectThrows<BrowserFailure> { read(WorkerWire.HANDSHAKE, *result, sample, sample) }
    }

    @Test
    fun keepsTheSevenMiBReplyBudgetWhenProfiling() = runTest {
        val url = "https://example.test/"
        val services = NavigationSession(Request(url = url), null, policy = ResourcePolicy.BROWSER) { true }
            .services(address(url))
        val html = "x".repeat(WorkerWire.DOCUMENT_BYTES)
        val kind = "script-src-elem"
        val bytes = (7 shl 20) - kind.length - "done0".length - url.length - html.length
        suspend fun render(inlineBytes: Int): RenderedDocument {
            val reply = frames(
                WorkerWire.HANDSHAKE, kind, "\n" + "x".repeat(inlineBytes - 1),
                "done", "0", "", url, html, "", "v1 1 2 3 4 5",
            )
            val pipe = jvmProtocol(ByteArrayInputStream(reply), ByteArrayOutputStream(), timings = WorkerTimings())
            return pipe.exchange(url, "", emptyList(), services)
        }
        expectThat(render(bytes).html.length).isEqualTo(html.length)
        expectThrows<BrowserFailure> { render(bytes + 1) }
    }

    @Test
    fun rejectsInvalidLengthsBeforeAllocating() = runTest {
        expectThrows<BrowserFailure> { exchange(byteArrayOf(-1, -1, -1, -1)) }
        expectThrows<BrowserFailure> { exchange(byteArrayOf(127, -1, -1, -1)) }
    }

    @Test
    fun rejectsUnknownOperationsAndTrailingMessages() = runTest {
        expectThrows<BrowserFailure> { exchange(frames("unknown")) }
        expectThrows<BrowserFailure> { exchange(frames("tick", "0")) }
        expectThrows<BrowserFailure> { exchange(frames("meta", "script-src *")) }
        expectThrows<BrowserFailure> { exchange(frames("frame", "0", "", "https://example.test/", "", "")) }
        val completed = frames("done", "0", "", "https://example.test/", "🦊", "")
        expectThat(exchange(completed).html).isEqualTo("🦊")
        expectThrows<BrowserFailure> { exchange(completed + frames("get", "late")) }
    }

    @Test
    fun boundsWorkerMessagesEvenWhenNoResourceBytesAreTransferred() = runTest {
        val requests = List(WorkerWire.REQUESTS + 1) { listOf("cookies", "") }.flatten()
        val reply = listOf("done", "0", "", "https://example.test/", "", "")
        expectThrows<BrowserFailure> { exchange(frames(*(requests + reply).toTypedArray())) }
    }

    @Test
    fun checksConsumedActionCount() = runTest {
        val actions = listOf(BrowserStep.Click("a"), BrowserStep.WaitFor("body"))
        fun result(count: String, destination: String) =
            frames("done", count, destination, "https://example.test/", "", "a\nb")
        val tooMany = List(WorkerWire.ACTIONS + 1) { actions.first() }
        expectThrows<BrowserFailure> { exchange(result(tooMany.size.toString(), ""), tooMany) }
        expectThrows<BrowserFailure> { exchange(result("invalid", ""), actions) }
        expectThrows<BrowserFailure> { exchange(result("-1", "next"), actions) }
        val redirect = exchange(result("0", "https://example.test/next"), actions)
        expectThat(redirect.navigation?.completedSteps).isEqualTo(0)
        expectThrows<BrowserFailure> { exchange(result("1", ""), actions) }
        expectThrows<BrowserFailure> { exchange(result("3", "next"), actions) }
        val reply = exchange(result("1", "next"), actions)
        expectThat(reply.navigation?.completedSteps).isEqualTo(1)
        expectThat(reply.scriptErrors).isEqualTo(listOf("a", "b"))
    }

    @Test
    fun rejectsMalformedLayoutRecords() = runTest {
        val page = RenderedDocument("", "https://example.test/")
        val capture = LayoutCapture()
        val records = listOf(
            "-1", "x p 0 0 0 5 5", "0 p 0 0 0 5 5", "-2 p 0 0 0 5 5", "-1 p 2 0 0 5 5",
            "-1 body 0 0 NaN 0 0", "-1 p 0 0 x 5 5", "-1 a 1 1 1 -1 4", "-1 a 1 1 1 4 -1",
        )
        for (invalid in records) {
            expectThrows<BrowserFailure> { capture.accept(page, invalid) }
        }
    }

    @Test
    @OptIn(ExperimentalDomBrowserApi::class)
    fun rejectsMalformedOrOversizedPreviewRecords() {
        val capture = LayoutCapture()
        capture.accept(RenderedDocument("", "https://example.test/"), "-1 body 0 0 0 640 480")
        for (frame in listOf("", "1:.", "0:257:x.", "0000000000:", "0:-1:", "0:1:.")) {
            expectThrows<BrowserFailure> { PreviewReader(frame).decode(capture.layout, null, null) }
        }
    }

    @Test
    @OptIn(ExperimentalDomBrowserApi::class)
    fun rejectsPreviewBeforeLaunchingAWorkerWhenTheDestinationIsDenied() = runTest {
        val browser = domBrowser(ResourcePolicy.BROWSER, allowUrl = { false })
        expectThrows<BrowserFailure> { browser.renderWithPreview(BrowserRequest("https://denied.invalid/")) }
    }

    @Test
    fun refusesUnsupportedTargets() {
        expectThat(BundledWorker.platform("Linux", "amd64")).isEqualTo("linuxX64")
        expectThat(BundledWorker.platform("Linux", "aarch64")).isEqualTo("linuxArm64")
        expectThat(BundledWorker.platform("Mac OS X", "arm64")).isEqualTo("macosArm64")
        expectThrows<BrowserFailure> { BundledWorker.platform("Mac OS X", "x86_64") }
        expectThrows<BrowserFailure> { BundledWorker.platform("Windows 11", "amd64") }
    }
}
