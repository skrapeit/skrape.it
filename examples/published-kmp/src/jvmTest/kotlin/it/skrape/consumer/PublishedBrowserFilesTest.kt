package it.skrape.consumer

import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserRequest
import it.skrape.browser.UnsupportedBrowserOperation
import it.skrape.browser.cdp.BrowserFile
import it.skrape.browser.cdp.BrowserReceipt
import it.skrape.browser.cdp.BrowserUpload
import it.skrape.browser.cdp.CdpBackend
import it.skrape.browser.cdp.DownloadTarget
import it.skrape.browser.cdp.download
import it.skrape.browser.cdp.supportedFileOperations
import it.skrape.browser.plan
import java.nio.file.Path
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.isEqualTo

class PublishedBrowserFilesTest {
    @Test
    fun checksFileOperationsWithoutLaunchingABrowser() {
        val chromium: BrowserBackend = CdpBackend(Path.of("chrome-headless-shell"))
        expectThat(chromium.supportedFileOperations).isEqualTo(setOf("input.files@1", "output.attachment@1"))
        val blood = CdpBackend.blood(Path.of("blood-browser"))
        expectThat(blood.supportedFileOperations).isEqualTo(emptySet())
        expectThrows<UnsupportedBrowserOperation> { send(blood) }.get { stepIndex }.isEqualTo(1)
    }

    private suspend fun send(browser: BrowserBackend): BrowserReceipt = browser.download(
        plan = BrowserRequest("https://shop.test/form").plan { waitForVisible("#send") },
        click = "#send",
        target = DownloadTarget(url = "https://shop.test/receipt", name = "order.pdf", maxBytes = 65536),
        upload = BrowserUpload(
            selector = "#orders",
            files = listOf(BrowserFile(name = "order.csv", bytes = "first,1".encodeToByteArray())),
        ),
    )
}
