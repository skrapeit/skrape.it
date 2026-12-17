package it.skrape.consumer

import it.skrape.browser.BrowserStep
import it.skrape.browser.BrowserSupport
import it.skrape.browser.extract
import it.skrape.browser.htmlunit.HtmlUnitBackend
import it.skrape.browser.moli.MoliBackend
import it.skrape.browser.moli.MoliFetchBackend
import it.skrape.browser.skrapeBlocking
import it.skrape.fetcher.ProxyConfig
import it.skrape.fetcher.proxyConfig
import it.skrape.fetcher.response
import it.skrape.fetcher.skrapeBlocking
import kotlin.test.Test
import kotlin.time.Duration.Companion.seconds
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

    private fun renderTitle(page: String, gateway: ProxyConfig? = null): String =
        skrapeBlocking(HtmlUnitBackend()) {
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
