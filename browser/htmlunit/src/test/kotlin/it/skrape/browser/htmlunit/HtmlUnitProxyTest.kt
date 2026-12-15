package it.skrape.browser.htmlunit

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.test.BrowserProxyContract
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import strikt.api.expectThrows
import strikt.assertions.contains
import strikt.assertions.isNotNull
import strikt.assertions.message

class HtmlUnitProxyTest : BrowserProxyContract(HtmlUnitBackend()) {
    @Test
    fun refusesToAuthenticateTheProxyHostAsAnOrigin() = runBlocking<Unit> {
        val request = BrowserRequest("http://127.0.0.1:3128/").apply {
            proxy {
                host = "127.0.0.1"
                port = 3128
                username = "account"
                password = "password"
            }
        }
        expectThrows<BrowserFailure> {
            HtmlUnitBackend().render(request)
        }.message.isNotNull().contains("proxy as a page origin")
    }

    @Test
    fun rejectsConflictingNavigationSettings() = runBlocking<Unit> {
        val request = BrowserRequest("https://example.test/").apply { proxy = "http://localhost:3128" }
        expectThrows<IllegalArgumentException> {
            HtmlUnitBackend { proxy = "http://localhost:8080" }.render(request)
        }
        expectThrows<IllegalArgumentException> {
            HtmlUnitBackend { headers { "Proxy-Authorization" to "invalid" } }.render(request)
        }
    }
}
