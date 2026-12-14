package it.skrape.browserpoc

import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.htmlDocument
import it.skrape.browser.skrape
import kotlin.time.Duration.Companion.seconds

internal suspend fun checkFormFixture(
    backend: BrowserBackend,
    includeJavaScript: Boolean = true,
): BrowserSnapshot = skrape(backend) {
    request {
        url = "http://127.0.0.1:38716/start"
        timeout = 15.seconds
        actions {
            waitFor("#ready")
            fill("input[name=name]", "mobile")
            if (includeJavaScript) {
                javascript("""
                    const field = document.querySelector('input[name=name]');
                    field.value = window.skrapeFixtureTransform(field.value);
                    field.setAttribute('data-script-ready', 'true');
                """)
                waitFor("[data-script-ready=true]")
            }
            click("button")
            waitFor("#submitted")
        }
    }
    response {
        check(url == "http://127.0.0.1:38716/page") { "Wrong final URL: $url" }
        htmlDocument {
            check(findFirst("#ready").text == "async fetch completed")
            val expected = if (includeJavaScript) "mobile-javascript" else "mobile"
            check(findFirst("#submitted").text == "submitted:$expected")
        }
        this
    }
}
