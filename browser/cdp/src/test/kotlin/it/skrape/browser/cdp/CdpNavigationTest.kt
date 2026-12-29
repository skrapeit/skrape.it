package it.skrape.browser.cdp

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.isFalse
import strikt.assertions.isTrue

class CdpNavigationTest {
    @Test
    fun onlyCancellationOfThePendingDocumentLetsTheActivePageResume() {
        val page = CdpNavigation("session", "main")
        page.receive(event("Page.lifecycleEvent", """"frameId":"main","loaderId":"active","name":"DOMContentLoaded""""))
        page.receive(event("Network.requestWillBeSent", """"frameId":"main","loaderId":"new","requestId":"now""""))
        page.receive(event("Network.loadingFailed", """"requestId":"old","canceled":true"""))
        expectThat(page.loading).isTrue()
        page.receive(event("Network.loadingFailed", """"requestId":"now","canceled":true"""))
        expectThat(page.loading).isFalse()
        expectThat(page.awaiting("active")).isFalse()
    }

    private fun event(method: String, data: String) = Json.parseToJsonElement(
        """{"sessionId":"session","method":"$method","params":{$data}}""",
    ).jsonObject
}
