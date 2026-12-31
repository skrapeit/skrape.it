package it.skrape.consumer

import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserRequest
import it.skrape.browser.cdp.CdpBackend
import it.skrape.browser.plan
import java.nio.file.Path
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.isEqualTo

class PublishedCdpTest {
    @Test
    fun selectsTheEnginePerInstanceWithoutStartingAProcess() {
        val existingFactory: (Path) -> BrowserBackend = ::CdpBackend
        val chromium = existingFactory(Path.of("chrome-headless-shell"))
        val blood = CdpBackend.blood(executable = Path.of("blood-browser"))
        expectThat(chromium.capabilities().backend).isEqualTo("Chromium CDP")
        expectThat(blood.capabilities().backend).isEqualTo("Blood Browser CDP")
        expectThat(CdpBackend(executable = Path.of("chrome")).capabilities().proxy.socks5).isEqualTo(true)
        expectThat(blood.capabilities().proxy.socks5).isEqualTo(false)
        val plan = BrowserRequest("https://example.test/").plan { waitForVisible("main") }
        plan.validateFor(chromium)
        expectThat("condition.visibility@1" in blood.supportedConditions).isEqualTo(false)
    }
}
