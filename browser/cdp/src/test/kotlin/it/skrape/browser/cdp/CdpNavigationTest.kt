package it.skrape.browser.cdp

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.isEqualTo
import strikt.assertions.isFalse
import strikt.assertions.isTrue

class CdpNavigationTest {
    @Test
    fun lateHeadersForTheActivePageSurviveANewerPendingRequest() {
        val page = CdpNavigation("session", "main")
        val url = "https://shop.test/"
        val current = """"frameId":"main","loaderId":"active","requestId":"old""""
        page.receive(event("Network.requestWillBeSent", current))
        page.receive(event(
            "Network.responseReceived",
            """$current,"response":{"status":200,"url":"$url","headers":{}}""",
        ))
        page.receive(event("Network.requestWillBeSent", """"frameId":"main","loaderId":"next","requestId":"new""""))
        for (id in listOf("old", "new")) {
            page.receive(event(
                "Network.responseReceivedExtraInfo",
                """"requestId":"$id","statusCode":200,"headers":{"X-Page":"$id"}""",
            ))
        }
        val active = checkNotNull(page.snapshot("active", url))
        expectThat(active.headers).isEqualTo(listOf("X-Page" to "old"))
    }

    @Test
    fun keepsTheActiveResponsesRawHeadersThroughANoContentNavigation() {
        val page = CdpNavigation("session", "main")
        val url = "https://shop.test/"
        val current = """"frameId":"main","loaderId":"active","requestId":"old""""
        val next = """"frameId":"main","loaderId":"new","requestId":"now""""
        page.receive(event("Network.requestWillBeSent", current))
        page.receive(event(
            "Network.responseReceived",
            """$current,"response":{"status":200,"url":"$url","headers":{}}""",
        ))
        page.receive(event(
            "Network.responseReceivedExtraInfo",
            """"requestId":"old","statusCode":200,"headers":{"Set-Cookie":"initial=1\nvisit=2"}""",
        ))
        page.receive(event("Network.requestWillBeSent", next))
        page.receive(event("Network.responseReceived", """$next,"response":{"status":204}"""))
        val active = checkNotNull(page.snapshot("active", url))
        expectThat(active.headers).isEqualTo(listOf("Set-Cookie" to "initial=1", "Set-Cookie" to "visit=2"))
    }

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
