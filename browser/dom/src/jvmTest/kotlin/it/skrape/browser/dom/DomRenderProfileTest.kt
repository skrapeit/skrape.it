package it.skrape.browser.dom

import it.skrape.browser.BrowserRequest
import it.skrape.browser.htmlDocument
import it.skrape.fetcher.Method
import it.skrape.fetcher.SkrapeResponse
import kotlin.time.Duration
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.isEqualTo
import strikt.assertions.isFalse
import strikt.assertions.isTrue

internal class DomRenderProfileTest {
    private val page = "https://shop.test/offer"
    private val request = BrowserRequest(page)

    @Test
    fun rejectsAnUninstrumentedRendererBeforeOpeningThePage() {
        val custom = ScriptRenderer { _, _, _, _ -> error("Unexpected render") }
        val browser = DomBackend(custom, { error("Unexpected transport") })
        expectThrows<IllegalArgumentException> { browser.renderWithProfile(request) }
    }

    @Test
    suspend fun measuresTheTransportEvenWhenThereIsNoHtmlWorker() {
        val body = "grün"
        val browser = DomBackend(BundledRenderer(), {
            SkrapeResponse.binary(
                body.encodeToByteArray(), SkrapeResponse.Status(200, "OK"), "text/plain", emptyMap(),
                cookies = emptyList(),
            )
        }) {
            method = Method.POST
            this.body = "é"
        }
        val report = browser.renderWithProfile(request)
        expectThat(report.requests).isEqualTo(1)
        expectThat(report.requestBodyBytes).isEqualTo(2L)
        expectThat(report.responseBodyBytes).isEqualTo(5L)
        expectThat(report.documents).isEqualTo(0)
        expectThat(report.launch).isEqualTo(Duration.ZERO)
        expectThat(report.transport <= report.elapsed).isTrue()
    }

    @Tag("dom-runtime")
    @Test
    suspend fun measuresNavigationOnceAndRetainsNoCountersAcrossCalls() {
        val hits = mutableListOf<String>()
        val body = """<a href="/landing">Go</a>"""
        val destination = """<output>large</output><script>document.title = 'private'</script>"""
        val browser = DomBackend(BundledRenderer(DomResourceProfile.EXTENDED), {
            hits += it.url
            when (it.url) {
                page -> response(body)
                "https://shop.test/landing" -> response("", 302, "Location" to "/order")
                "https://shop.test/order" -> response(destination)
                else -> error("Unexpected request")
            }
        })
        val plan = BrowserRequest(page).apply { actions { click("a"); waitFor("output") } }
        repeat(2) {
            val report = browser.renderWithProfile(plan)
            report.snapshot.htmlDocument {
                expectThat(findSingle("output").text).isEqualTo("large")
                expectThat(titleText).isEqualTo("private")
            }
            expectThat(report.requests).isEqualTo(3)
            expectThat(report.documents).isEqualTo(2)
            expectThat(report.responseBodyBytes).isEqualTo((body.length + destination.length).toLong())
            expectThat(report.snapshotBytes).isEqualTo(report.snapshot.html.encodeToByteArray().size)
            expectThat(report.scriptErrors).isEqualTo(0)
            expectThat(report.toString().contains("private")).isFalse()
            val stages = listOf(
                report.launch, report.initialization, report.parsing, report.scripting, report.serialization,
            )
            expectThat(stages.all { time -> time.isPositive() }).isTrue()
            expectThat(stages.reduce(Duration::plus) + report.parentWait <= report.elapsed).isTrue()
        }
        expectThat(hits.size).isEqualTo(6)
    }

    @Tag("dom-runtime")
    @Test
    suspend fun filtersOnlyTheChosenResourceAndKeepsRequiredStylesAndScripts() {
        val html = """
            <link rel="stylesheet" href="/offer.css">
            <b id="price">pending</b>
            <script src="/optional.js"></script><script src="/price.js"></script>
        """.trimIndent()
        val sheet = "https://shop.test/offer.css"
        val required = "https://shop.test/price.js"
        val optional = "https://shop.test/optional.js"
        val script = """
            const price = document.querySelector('#price')
            if (getComputedStyle(price).color === 'blue') price.textContent = '499'
        """.trimIndent()
        val backend = DomBackend(BundledRenderer(), {
            when (it.url) {
                page -> response(html)
                sheet -> response("#price {color: blue}")
                required -> response(script)
                optional -> response("document.title = 'extra'")
                else -> error("Unexpected request")
            }
        }).withResourcePolicy(ResourcePolicy.BROWSER)
        fun DomRenderProfile.price() = snapshot.htmlDocument { findSingle("#price").text }
        val baseline = backend.renderWithProfile(request)
        val filtered = backend.withSkippedResources(setOf(optional))
        val selected = filtered.renderWithProfile(request)
        expectThat(baseline.price()).isEqualTo("499")
        expectThat(selected.price()).isEqualTo("499")
        expectThat(selected.requests).isEqualTo(3)
        expectThat(selected.responseBodyBytes < baseline.responseBodyBytes).isTrue()
        expectThat(selected.parentWait.isPositive()).isTrue()
        for (needed in listOf(sheet, required)) {
            val incomplete = backend.withSkippedResources(setOf(needed)).renderWithProfile(request)
            expectThat(incomplete.price()).isEqualTo("pending")
        }
        expectThat(filtered.withSkippedResources(emptySet()).render(request).html).isEqualTo(baseline.snapshot.html)
    }

    @Tag("dom-runtime")
    @Test
    suspend fun concurrentRendersDoNotShareNetworkOrScriptCounters() {
        val entered = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        val browser = DomBackend(BundledRenderer(1), {
            when (it.url) {
                page -> {
                    entered.complete(Unit)
                    resume.await()
                    response("<script src='/fail.js'></script>")
                }
                "https://shop.test/fail.js" -> response("throw Error('private failure')")
                else -> response("<p>static</p>")
            }
        })
        coroutineScope {
            val first = async { browser.renderWithProfile(request) }
            entered.await()
            val second = browser.renderWithProfile(BrowserRequest("https://shop.test/static"))
            resume.complete(Unit)
            val report = first.await()
            expectThat(report.requests).isEqualTo(2)
            expectThat(report.scriptErrors).isEqualTo(1)
            expectThat(second.requests).isEqualTo(1)
            expectThat(second.scriptErrors).isEqualTo(0)
            expectThat(second.scripting).isEqualTo(Duration.ZERO)
        }
    }

    @Tag("dom-runtime")
    @Test
    suspend fun cancellationWhileWaitingForAScriptReleasesTheOnlyWorkerPermit() {
        val pending = CompletableDeferred<Unit>()
        val backend = DomBackend(BundledRenderer(1), {
            when (it.url) {
                page -> response("""<script src="/hold.js"></script>""")
                "https://shop.test/hold.js" -> {
                    pending.complete(Unit)
                    awaitCancellation()
                }
                else -> response("<p>done</p>")
            }
        })
        coroutineScope {
            val running = async { backend.renderWithProfile(request) }
            pending.await()
            running.cancelAndJoin()
            expectThat(running.isCancelled).isTrue()
        }
        val next = backend.renderWithProfile(BrowserRequest("https://shop.test/next"))
        expectThat(next.requests).isEqualTo(1)
        expectThat(next.documents).isEqualTo(1)
    }
}
