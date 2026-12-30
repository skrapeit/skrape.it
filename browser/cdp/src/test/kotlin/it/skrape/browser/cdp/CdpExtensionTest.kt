package it.skrape.browser.cdp

import it.skrape.browser.BrowserRequest
import it.skrape.browser.UnsupportedBrowserOption
import it.skrape.browser.UnsupportedBrowserOperation
import it.skrape.browser.plan
import java.nio.file.Path
import org.junit.jupiter.api.Test
import strikt.api.expectThrows

class CdpExtensionTest {
    @Test
    fun rejectsUnqualifiedOperationsBeforeOpeningTheExecutable() {
        val missing = Path.of("missing-browser")
        val request = BrowserRequest("https://example.test/")
        val extension = object : CdpExtension {
            override fun afterActions(page: CdpPage, navigation: CdpNavigation) = error("Unexpected action")
        }
        expectThrows<UnsupportedBrowserOption> {
            CdpBackend.blood(missing).renderWith(request.plan { click("#buy") }, extension)
        }
        expectThrows<UnsupportedBrowserOperation> {
            CdpBackend.blood(missing).execute(request.plan { click("#buy"); waitForVisible("main") })
        }
    }
}
