package it.skrape.consumer

import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserStep
import it.skrape.browser.BrowserSupport
import it.skrape.browser.dom.DomPageSession
import it.skrape.browser.dom.DomResourceProfile
import it.skrape.browser.dom.ExperimentalDomBrowserApi
import it.skrape.browser.dom.ResourcePolicy
import it.skrape.browser.dom.domBrowser
import it.skrape.browser.extract
import it.skrape.browser.htmlunit.HtmlUnitBackend
import it.skrape.browser.moli.MoliBackend
import it.skrape.browser.moli.MoliFetchBackend
import it.skrape.browser.skrapeBlocking
import it.skrape.core.htmlDocument
import it.skrape.fetcher.ProxyConfig
import it.skrape.fetcher.proxyConfig
import it.skrape.fetcher.response
import it.skrape.fetcher.skrapeBlocking
import kotlin.time.Duration.Companion.seconds
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.isEqualTo

class PublishedBrowserTest {
    @Test
    fun exposesBothMoliModesWithoutInstallingTheRuntime() {
        val backend = MoliBackend()
        val wait = BrowserStep.WaitFor("a")
        val script = BrowserStep.JavaScript("document.title = 'rendered'")
        val fetch = backend.capabilities(listOf(wait, script))
        expectThat(fetch.navigation.status).isEqualTo(BrowserSupport.GUARANTEED)
        expectThat(backend.capabilities(listOf(script, wait)).navigation.status)
            .isEqualTo(BrowserSupport.CONDITIONAL)
        expectThat(MoliFetchBackend().capabilities().maxWaits).isEqualTo(1)
    }

    @Test
    fun sharesAnAuthenticatedProxyAcrossHttpAndHtmlUnit() {
        val gateway = proxyConfig {
            host = "127.0.0.1"
            port = 18765
            username = "user"
            password = "pass:@%"
        }
        val page = "http://origin.test/page"
        val status = skrapeBlocking {
            request {
                url = page
                proxyConfig = gateway
            }
            response { status.code }
        }
        expectThat(status).isEqualTo(200)
        expectThat(renderTitle(page, gateway)).isEqualTo("Published library rendered")
    }

    @Test
    fun rendersThePageBeforeReadingTheTitle() {
        expectThat(renderTitle("http://127.0.0.1:18765/page")).isEqualTo("Published library rendered")
    }

    @Test
    fun rendersWithTheBundledWorker() {
        val page = "http://127.0.0.1:18765/page"
        for (backend in listOf(domBrowser(), domBrowser(profile = DomResourceProfile.EXTENDED))) {
            expectThat(renderTitle(page, backend = backend)).isEqualTo("Published library rendered")
        }
    }

    @Test
    fun rendersWithBrowserResourceChecks() {
        val page = "http://127.0.0.1:18765/page"
        for (policy in listOf(ResourcePolicy.BROWSER, ResourcePolicy.BROWSER_WITH_REQUESTS)) {
            val backend = domBrowser(resourcePolicy = policy, allowUrl = { it.startsWith("http://127.0.0.1:18765/") })
            expectThat(renderTitle(page, backend = backend)).isEqualTo("Published library rendered")
        }
    }

    @Test
    @OptIn(ExperimentalDomBrowserApi::class)
    suspend fun keepsAnOfflineDocumentBetweenActions() {
        DomPageSession.animated("<script>requestAnimationFrame(t => window.at = t)</script>", read = "window.at").use {
            it.snapshot()
            val frame = it.animationFrame(elapsedMillis = 16)
            expectThat(frame.result).isEqualTo("16")
            expectThat(frame.pending).isEqualTo(false)
        }
        DomPageSession("<p>one</p>").use { page ->
            page.snapshot { javascript("window.value = 41") }
            val next = page.snapshot { javascript("document.querySelector('p').textContent = String(++value)") }
            expectThat(htmlDocument(next.html).findSingle("p").text).isEqualTo("42")
            val layout = page.inspect()
            expectThat(layout.boxes.last().tag).isEqualTo("p")
            expectThat(layout.document.html).isEqualTo(next.html)
            val preview = page.preview(read = "value")
            expectThat(preview.scriptResult).isEqualTo("42")
            expectThat(preview.styles.last().fontSize).isEqualTo("16px")
            expectThat(preview.textRuns.single().text).isEqualTo("42")
        }
    }

    private fun renderTitle(
        page: String,
        gateway: ProxyConfig? = null,
        backend: BrowserBackend = HtmlUnitBackend(),
    ): String =
        skrapeBlocking(backend) {
            request {
                url = page
                if (gateway != null) proxyConfig = gateway
                timeout = 15.seconds
                headers { "Accept-Language" to "de-DE" }
                actions { javascript("document.title += ' rendered'") }
            }
            extract { titleText }
        }
}
