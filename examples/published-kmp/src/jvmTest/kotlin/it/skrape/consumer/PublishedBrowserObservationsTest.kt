package it.skrape.consumer

import it.skrape.browser.BrowserNavigationKind
import it.skrape.browser.BrowserObservationExecutor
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

class PublishedBrowserObservationsTest {
    @Test
    fun selectsAnObserverBeforeOpeningTheOrderForm() {
        val shop = "https://example.test"
        val plan = BrowserRequest("$shop/cart").plan {
            click("#open")
            waitForNavigation(click = "#next", url = "$shop/checkout")
            waitForNavigation(click = "#size", url = "$shop/large", kind = BrowserNavigationKind.HISTORY)
            waitForResponse(click = "#buy", url = "$shop/order", method = "POST", status = 201)
            waitForText("#state", "Paid")
        }
        val chromium: BrowserObservationExecutor = CdpBackend(Path.of("chrome"))
        plan.validateFor(chromium)
        expectThat(chromium.supportedObservations).isEqualTo(setOf("observe.navigation@1", "observe.response@1"))

        val unsupported = listOf(
            CdpBackend.blood(Path.of("blood")),
            domBrowser().withConditions(),
            RemotePlanBackend("$shop/render", "test-token"),
        )
        for (backend in unsupported) {
            expectThrows<UnsupportedBrowserOperation> { plan.validateFor(backend) }
                .get { stepIndex }.isEqualTo(1)
        }
    }
}
