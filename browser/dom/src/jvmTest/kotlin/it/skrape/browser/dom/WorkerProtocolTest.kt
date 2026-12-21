package it.skrape.browser.dom

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserStep
import it.skrape.browser.protocol.WorkerWire
import kotlinx.coroutines.test.runTest
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.isEqualTo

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
        WorkerProtocol(ByteArrayInputStream(data), ByteArrayOutputStream())
            .exchange("https://example.test/", "", steps, offline)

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
