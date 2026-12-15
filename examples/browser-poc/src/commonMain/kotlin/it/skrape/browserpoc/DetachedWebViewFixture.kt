package it.skrape.browserpoc

import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserRequest
import it.skrape.browser.UnsupportedBrowserOption
import it.skrape.browser.htmlDocument
import it.skrape.browser.skrape
import kotlin.time.Duration.Companion.seconds

internal suspend fun checkWebViewProxyRejection(backend: BrowserBackend) {
    val request = BrowserRequest("http://127.0.0.1:38716/mobile-form").apply {
        proxy = "http://127.0.0.1:1"
    }
    check(runCatching { backend.render(request) }.exceptionOrNull() is UnsupportedBrowserOption)
}

internal suspend fun checkDetachedWebViewForm(backend: BrowserBackend) = skrape(backend) {
    request {
        url = "http://127.0.0.1:38716/mobile-form"
        timeout = 15.seconds
        actions {
            waitFor("#ready")
            fill("input", "mobile")
            javascript("""
                const field = document.querySelector('input');
                field.value = window.skrapeFixtureTransform(field.value);
            """)
            click("button")
            waitFor("#mobile-result")
        }
    }
    response {
        val destination = "http://127.0.0.1:38716/mobile-result?q=mobile-javascript"
        check(url == destination) { "Unexpected form destination $url" }
        check(htmlDocument { findFirst("#mobile-result").text } == "mobile-javascript")
        check(navigation?.status == 418) { "Unexpected navigation status ${navigation?.status}" }
        check(navigation?.responseUrl == destination)
    }
}
