package it.skrape.browser.cdp

import it.skrape.browser.BrowserPlanBuilder
import it.skrape.browser.BrowserRequest
import it.skrape.browser.UnsupportedBrowserOperation
import it.skrape.browser.plan
import java.nio.file.Path
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.isEqualTo

class CdpControlTest {
    @Test
    fun acceptsEachControlOnChromiumAndRejectsItOnBloodBeforeOpeningTheFile(@TempDir dir: Path) {
        val path = dir.resolve("missing")
        val chromium = CdpBackend(path)
        val blood = CdpBackend.blood(path)
        val controls = listOf<BrowserPlanBuilder.() -> Unit>(
            { select("select", "XL") }, { check("#box") }, { uncheck("#box") },
            { scrollTo("footer") }, { hover("nav") },
        )
        for (control in controls) {
            val plan = BrowserRequest("https://example.test/").plan { click("#first"); control() }
            plan.validateFor(chromium)
            val failure = expectThrows<UnsupportedBrowserOperation> { blood.execute(plan) }
            failure.get { stepIndex }.isEqualTo(1)
        }
        expectThat(blood.supportedControls).isEqualTo(emptySet())
    }
}
