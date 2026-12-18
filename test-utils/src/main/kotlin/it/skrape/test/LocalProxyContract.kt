package it.skrape.test

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.fetcher.Request
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import strikt.api.expectThrows
import strikt.assertions.contains
import strikt.assertions.isNotNull
import strikt.assertions.message

public abstract class LocalProxyContract(private val factory: LocalBrowserFactory) : BrowserProxyContract(factory()) {
    @Test
    public fun refusesToAuthenticateTheProxyHostAsAnOrigin(): Unit = runBlocking<Unit> {
        val request = BrowserRequest("http://127.0.0.1:3128/").apply {
            proxy {
                host = "127.0.0.1"
                port = 3128
                username = "account"
                password = "password"
            }
        }
        expectThrows<BrowserFailure> {
            factory().render(request)
        }.message.isNotNull().contains("proxy as a page origin")
    }

    @Test
    public fun rejectsConflictingNavigationSettings(): Unit = runBlocking<Unit> {
        val request = BrowserRequest("https://example.test/").apply { proxy = "http://localhost:3128" }
        expectThrows<IllegalArgumentException> {
            factory { proxy = "http://localhost:8080" }.render(request)
        }
        expectThrows<IllegalArgumentException> {
            factory { headers { "Proxy-Authorization" to "invalid" } }.render(request)
        }
    }
}
