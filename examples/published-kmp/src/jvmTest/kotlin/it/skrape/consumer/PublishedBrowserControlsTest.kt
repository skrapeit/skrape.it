package it.skrape.consumer

import it.skrape.browser.BrowserControlExecutor
import it.skrape.browser.BrowserRequest
import it.skrape.browser.UnsupportedBrowserOperation
import it.skrape.browser.cdp.CdpBackend
import it.skrape.browser.dom.domBrowser
import it.skrape.browser.dom.withConditions
import it.skrape.browser.plan
import it.skrape.browser.remote.RemotePlanBackend
import java.nio.file.Path
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.isEqualTo

class PublishedBrowserControlsTest {
    @Test
    fun selectsChromiumBeforeSubmittingAnOrder() {
        val plan = BrowserRequest("https://example.test/shop").plan {
            waitFor("form")
            select(selector = "#size", value = "XL")
            check(selector = "#delivery")
            uncheck(selector = "#pickup")
            scrollTo(selector = "#more")
            waitForCount(".item", 3)
            hover(selector = "#menu")
            waitForVisible("#details")
        }
        val browser: BrowserControlExecutor = CdpBackend(Path.of("chrome"))
        plan.validateFor(browser)
        expectThat("control.hover@1" in browser.supportedControls).isEqualTo(true)

        val others = listOf(
            CdpBackend.blood(Path.of("blood")),
            domBrowser().withConditions(),
            RemotePlanBackend("https://example.test/plan", "test-token"),
        )
        for (backend in others) {
            expectThrows<UnsupportedBrowserOperation> { plan.validateFor(backend) }
                .get { stepIndex }.isEqualTo(1)
        }
    }
}
