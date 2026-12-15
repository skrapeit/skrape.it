package it.skrape.consumer

import it.skrape.browser.htmlDocument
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
                proxy(gateway)
            }
            response { responseStatus.code }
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
                if (gateway != null) proxy(gateway)
                timeout = 15.seconds
                headers { "Accept-Language" to "de-DE" }
                actions { javascript("document.title += ' rendered'") }
            }
            response { htmlDocument { titleText } }
        }
}
