package it.skrape.browser.cdp

import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.UnsupportedBrowserOperation
import it.skrape.browser.plan
import java.nio.file.Path
import kotlin.time.Duration.Companion.seconds
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.contains
import strikt.assertions.isEqualTo
import strikt.assertions.isNotNull
import strikt.assertions.message

class BrowserFilesTest {
    private val browser = CdpBackend(Path.of("missing"))
    private val receipt = "https://shop.test/receipt"
    private val plan = BrowserRequest("https://shop.test/form").plan { waitFor("#ready") }

    @Test
    fun rejectsOtherBackendsBeforeRenderingAnyPrefix() {
        var renders = 0
        val custom = BrowserBackend { renders++; BrowserSnapshot("", it.url) }
        val blood = CdpBackend.blood(Path.of("missing"))
        for (backend in listOf(custom, blood)) {
            expectThat(backend.supportedFileOperations).isEqualTo(emptySet())
            val failure = expectThrows<UnsupportedBrowserOperation> {
                backend.download(plan, click = "#pay", target = DownloadTarget(receipt, "order.pdf"))
            }
            failure.get { stepIndex }.isEqualTo(1)
        }
        expectThat(renders).isEqualTo(0)
    }

    @Test
    fun rejectsMutatingPrefixesAndIncompatibleSettingsBeforeLaunch() {
        val invalid = BrowserRequest("https://shop.test/form").plan { waitForVisible("main"); click("#submit") }
        expectThrows<UnsupportedBrowserOperation> {
            browser.download(invalid, "#send", DownloadTarget(receipt, "ok.bin"))
        }.get { stepIndex }.isEqualTo(1)
        val control = BrowserRequest("https://shop.test/form").plan { waitFor("#ready"); check("#terms") }
        control.validateFor(browser)
        expectThrows<UnsupportedBrowserOperation> {
            browser.download(control, "#send", DownloadTarget(receipt, "ok.bin"))
        }.get { stepIndex }.isEqualTo(1)
        val headers = BrowserRequest("https://shop.test/", headers = mapOf("X-User" to "abc")).plan {}
        expectThrows<IllegalArgumentException> { browser.download(headers, "#pay", DownloadTarget(receipt, "ok.bin")) }
            .message.isNotNull().contains("headers")
        expectThrows<IllegalArgumentException> { DownloadTarget(receipt, "ok.bin", maxBytes = 0) }
            .message.isNotNull().contains("limit")
    }

    @Test
    fun enforcesTheSharedDeadlineAndOperationLimitBeforeLaunch() {
        val page = "https://shop.test/"
        val target = DownloadTarget(receipt, "order.bin")
        val tooLong = BrowserRequest(page, timeout = 61.seconds).plan {}
        expectThrows<IllegalArgumentException> { browser.download(tooLong, "#pay", target) }
            .message.isNotNull().contains("deadline")
        val full = BrowserRequest(page).plan { repeat(64) { waitForVisible("#ready") } }
        expectThrows<IllegalArgumentException> { browser.download(full, "#pay", target) }
            .message.isNotNull().contains("operations")
        val almostFull = BrowserRequest(page).plan { repeat(63) { waitForVisible("#ready") } }
        val upload = BrowserUpload("#input", listOf(BrowserFile("one.csv", byteArrayOf(1))))
        expectThrows<IllegalArgumentException> { browser.download(almostFull, "#pay", target, upload) }
            .message.isNotNull().contains("operations")
    }

    @ParameterizedTest
    @ValueSource(strings = ["", ".", "..", ".profile", "../a", "foo/bar", "C:\\file", "con.txt", "a.out.", "a\u0000b"])
    fun validatesNamesInBothDirectionsBeforeLaunch(name: String) {
        expectThrows<IllegalArgumentException> { BrowserFile(name, byteArrayOf(1)) }
        expectThrows<IllegalArgumentException> { DownloadTarget(receipt, name) }
            .message.isNotNull().contains("name")
    }

    @ParameterizedTest
    @ValueSource(strings = ["file:///tmp/x", "https://shop.test:8443/x", "https://shop.test@evil.test/", "/receipt"])
    fun rejectsUnsafeDestinationsBeforeLaunch(destination: String) {
        expectThrows<IllegalArgumentException> { browser.download(plan, "#pay", DownloadTarget(destination, "ok.bin")) }
            .message.isNotNull().contains("URL")
    }

    @Test
    fun protectsFileContentsAndBoundsTheWholeUpload() {
        val raw = byteArrayOf(3, 5)
        val original = BrowserFile("input.csv", raw)
        val files = mutableListOf(original)
        val upload = BrowserUpload("#input", files)
        raw.fill(0)
        files.clear()
        original.bytes.fill(0)
        expectThat(upload.files.single().bytes.toList()).isEqualTo(listOf<Byte>(3, 5))
        val duplicate = BrowserFile("INPUT.csv", byteArrayOf(1))
        expectThrows<IllegalArgumentException> { BrowserUpload("#input", listOf(original, duplicate)) }
        expectThrows<IllegalArgumentException> { BrowserUpload("#input", emptyList()) }
        expectThrows<IllegalArgumentException> {
            BrowserUpload("#input", List(5) { BrowserFile("input-$it", byteArrayOf(1)) })
        }
        val full = BrowserFile("full", ByteArray(4 shl 20))
        expectThrows<IllegalArgumentException> { BrowserUpload("#input", listOf(original, full)) }
        expectThrows<IllegalArgumentException> { BrowserFile("larger", ByteArray((4 shl 20) + 1)) }
    }
}
