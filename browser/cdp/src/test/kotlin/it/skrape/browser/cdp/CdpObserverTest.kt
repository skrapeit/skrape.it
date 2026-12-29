package it.skrape.browser.cdp

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserObservation
import it.skrape.browser.BrowserPlan
import it.skrape.browser.BrowserRequest
import it.skrape.browser.UnsupportedBrowserOperation
import it.skrape.browser.plan
import java.nio.file.Path
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.isEqualTo
import strikt.assertions.isFalse
import strikt.assertions.isTrue

class CdpObserverTest {
    private val url = "https://shop.test/price"
    private val response = BrowserObservation.Response("button", url)
    private val document = BrowserObservation.Navigation("a", "$url#large")

    @Test
    fun rejectsBothObserversOnBloodBeforeOpeningTheFile(@TempDir dir: Path) {
        val missing = dir.resolve("missing")
        val blood = CdpBackend.blood(missing)
        for (observation in listOf(document, response)) {
            val prefix = BrowserRequest(url).plan { click("#earlier") }
            val plan = BrowserPlan(prefix.request, prefix.operations + observation)
            plan.validateFor(CdpBackend(missing))
            expectThrows<UnsupportedBrowserOperation> { blood.execute(plan) }.get { stepIndex }.isEqualTo(1)
        }
    }

    @Test
    fun waitsForTheCommittedDestinationLoaderAndIgnoresAStaleRedirect() {
        val observer = CdpObserver(document, "main", "initial")
        val redirect = ""","redirectResponse":{"status":302}"""
        observer.receive(request("before", "Document", redirect, "old"))
        observer.receive(committed("old"))
        observer.receive(ready("old"))
        expectThat(observer.matched).isFalse()
        observer.receive(request("after", "Document", "", "new"))
        observer.receive(request("after", "Document", redirect, "new"))
        observer.receive(committed("new"))
        observer.receive(ready("old"))
        expectThat(observer.matched).isFalse()
        observer.receive(ready("new"))
        expectThat(observer.matched).isTrue()
    }

    @Test
    fun ignoresStaleRedirectsAndUnrelatedRequestsAndKeepsTheFirstMatch() {
        val observer = CdpObserver(response, "main", "initial")
        val redirect = ""","redirectResponse":{"status":302}"""
        observer.receive(request("before", extra = redirect))
        observer.receive(received("before"))
        observer.receive(request("after"))
        observer.receive(received("another"))
        expectThat(observer.matched).isFalse()
        observer.receive(request("after", extra = redirect))
        observer.receive(received("after"))
        observer.receive(received("another"))
        expectThat(observer.matched).isTrue()
    }

    @Test
    fun retiresOldDataRequestsAndIgnoresDocumentsWhoseNavigationPredatesTheClick() {
        val observer = CdpObserver(response, "main", "initial")
        observer.receive(request("in-flight"))
        observer.receive(committed("before"))
        observer.receive(received("in-flight"))
        observer.receive(request("stale", loader = "before"))
        observer.receive(received("stale", loader = "before"))
        expectThat(observer.matched).isFalse()
        observer.receive(request("document", "Document", loader = "destination"))
        observer.receive(committed("destination"))
        observer.receive(request("fresh", loader = "destination"))
        observer.receive(received("fresh", loader = "destination"))
        expectThat(observer.matched).isTrue()
    }

    @Test
    fun boundsOutstandingDataRequestsAndReleasesCompletedOrCancelledEntries() {
        val observer = CdpObserver(response, "main", "initial")
        repeat(256) { observer.receive(request(it.toString())) }
        observer.receive(received("0", 404))
        observer.receive(request("next"))
        observer.receive(event("Network.loadingFailed", """"requestId":"next","type":"Fetch""""))
        observer.receive(request("replacement"))
        expectThrows<BrowserFailure> { observer.receive(request("excess")) }
        expectThat(observer.matched).isFalse()
    }

    @Test
    fun dataEventsDoNotReplaceDocumentMetadata() {
        val navigation = CdpNavigation("session", "main")
        navigation.receive(request("page", "Document"))
        navigation.receive(received("page", 418, "Document"))
        navigation.receive(ready("initial"))
        navigation.receive(request("data"))
        navigation.receive(received("data"))
        expectThat(navigation.loading).isFalse()
        expectThat(navigation.snapshot("initial", url)?.status).isEqualTo(418)
    }

    private fun request(id: String, type: String = "Fetch", extra: String = "", loader: String = "initial") =
        event("Network.requestWillBeSent", """
            "type":"$type","frameId":"main","loaderId":"$loader","requestId":"$id",
            "request":{"method":"GET","url":"$url"}$extra
        """)

    private fun received(id: String, status: Int = 200, type: String = "Fetch", loader: String = "initial") =
        event("Network.responseReceived", """
            "type":"$type","frameId":"main","loaderId":"$loader","requestId":"$id",
            "response":{"url":"$url","status":$status,"headers":{}}
        """)

    private fun ready(loader: String) = event(
        "Page.lifecycleEvent", """"frameId":"main","name":"DOMContentLoaded","loaderId":"$loader"""",
    )

    private fun committed(loader: String) = event(
        "Page.frameNavigated", """"frame":{"id":"main","url":"$url","urlFragment":"#large","loaderId":"$loader"}""",
    )

    private fun event(method: String, fields: String) =
        Json.parseToJsonElement("""{"sessionId":"session","method":"$method","params":{$fields}}""").jsonObject
}
