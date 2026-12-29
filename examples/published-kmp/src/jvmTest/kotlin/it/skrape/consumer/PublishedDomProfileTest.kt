package it.skrape.consumer

import it.skrape.browser.BrowserRequest
import it.skrape.browser.dom.DomRenderProfile
import it.skrape.browser.dom.domBrowser
import it.skrape.browser.dom.renderWithProfile
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.isEqualTo

class PublishedDomProfileTest {
    @Test
    suspend fun measuresTheSamePageThatItReturns() {
        val page = BrowserRequest("http://127.0.0.1:18765/page")
        val profile: DomRenderProfile = domBrowser().renderWithProfile(page)
        expectThat(profile.documents).isEqualTo(1)
        expectThat(profile.snapshotBytes).isEqualTo(profile.snapshot.html.encodeToByteArray().size)
        expectThat(profile.requests > 0 && profile.responseBodyBytes > 0).isEqualTo(true)
        expectThat(profile.launch.isPositive() && profile.parsing.isPositive()).isEqualTo(true)
    }
}
