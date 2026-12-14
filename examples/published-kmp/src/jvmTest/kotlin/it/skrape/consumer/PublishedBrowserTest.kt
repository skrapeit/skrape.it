package it.skrape.consumer

import it.skrape.browser.htmlDocument
import it.skrape.browser.htmlunit.HtmlUnitBackend
import it.skrape.browser.skrapeBlocking
import kotlin.test.Test
import kotlin.time.Duration.Companion.seconds
import strikt.api.expectThat
import strikt.assertions.isEqualTo

class PublishedBrowserTest {
    @Test
    fun rendersThePageBeforeReadingTheTitle() {
        val title = skrapeBlocking(HtmlUnitBackend()) {
            request {
                url = "http://127.0.0.1:18765/page"
                timeout = 15.seconds
                actions { javascript("document.title += ' rendered'") }
            }
            response { htmlDocument { titleText } }
        }

        expectThat(title).isEqualTo("Published library rendered")
    }
}
