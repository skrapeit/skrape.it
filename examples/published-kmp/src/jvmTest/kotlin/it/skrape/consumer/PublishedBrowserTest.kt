package it.skrape.consumer

import it.skrape.browser.BrowserBackend
import it.skrape.browser.scripted.scriptedBrowser
import it.skrape.browser.extract
import it.skrape.browser.htmlunit.HtmlUnitBackend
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
        val title = renderTitle("http://127.0.0.1:18765/page", backend = scriptedBrowser())
        expectThat(title).isEqualTo("Published library rendered")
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
