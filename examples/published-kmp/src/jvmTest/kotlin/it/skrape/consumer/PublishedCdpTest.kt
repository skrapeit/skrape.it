package it.skrape.consumer

import it.skrape.browser.BrowserBackend
import it.skrape.browser.cdp.CdpBackend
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
    }
}
