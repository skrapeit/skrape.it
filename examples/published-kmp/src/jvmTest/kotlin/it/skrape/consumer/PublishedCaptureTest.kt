package it.skrape.consumer

import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserRequest
import it.skrape.browser.UnsupportedBrowserOption
import it.skrape.browser.cdp.BrowserCapture
import it.skrape.browser.cdp.CaptureFormat
import it.skrape.browser.cdp.CdpBackend
import it.skrape.browser.cdp.capture
import it.skrape.browser.cdp.supportedCaptureFormats
import it.skrape.browser.plan
import java.nio.file.Path
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.isEqualTo

class PublishedCaptureTest {
    @Test
    fun selectsOnlyExplicitlySupportedFormatsBeforeRendering() {
        val formats = setOf(CaptureFormat.PNG, CaptureFormat.PDF)
        val chromium = CdpBackend(Path.of("chrome"))
        val blood = CdpBackend.blood(Path.of("blood-browser"))
        expectThat(chromium.supportedCaptureFormats).isEqualTo(formats)
        expectThat(blood.supportedCaptureFormats).isEqualTo(formats)
        val unavailable = BrowserBackend { error("Unexpected navigation") }
        val plan = BrowserRequest("https://example.test/").plan {
            click("#submit")
            waitForText("#status", "paid")
        }
        expectThrows<UnsupportedBrowserOption> {
            val receipt: BrowserCapture = unavailable.capture(
                plan = plan,
                format = CaptureFormat.PDF,
                viewportWidth = 1280,
                viewportHeight = 720,
                maxBytes = 1_000_000,
            )
            error("Unexpected ${receipt.format} capture")
        }
    }
}
