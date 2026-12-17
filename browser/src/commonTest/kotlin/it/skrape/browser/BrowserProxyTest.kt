package it.skrape.browser

import it.skrape.fetcher.ProxyProtocol
import it.skrape.fetcher.proxyConfig
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class BrowserProxyTest {
    private val page = "https://example.test/"

    @Test
    fun modelSurvivesBothEntryPoints() = runTest {
        val gateway = proxyConfig { host = "localhost"; port = 8080 }
        val recorded = mutableListOf<BrowserRequest>()
        val browser = object : BrowserBackend {
            override fun capabilities(steps: List<BrowserStep>) =
                BrowserCapabilities("test", proxy = ProxyCapabilities(http = true), requestHeaders = true)

            override suspend fun render(request: BrowserRequest): BrowserSnapshot {
                recorded.add(request)
                return BrowserSnapshot("ok", request.url, Navigation(200))
            }
        }
        skrape(browser) {
            request {
                url = page
                proxyConfig = gateway
                headers { "X-Field" to "old" }
                headers { "x-field" to "secret" }
            }
            response { html }
        }
        browser.asFetcher().fetch(BrowserRequest(page).apply { proxy = gateway.endpoint })
        assertEquals(listOf(gateway, gateway), recorded.map { it.proxyConfig })
        assertEquals(mapOf("x-field" to "secret"), recorded.first().headers)
        assertFalse("secret" in recorded.first().toString())
    }

    @Test
    fun undeclaredOptionsNeverStartACustomBackend() = runTest {
        val browser = BrowserBackend { error("must not render") }
        assertFailsWith<UnsupportedBrowserOption> {
            skrape(browser) {
                request { url = page; proxy = "http://localhost:3128" }
                response { html }
            }
        }
        assertFailsWith<UnsupportedBrowserOption> {
            browser.asFetcher().fetch(BrowserRequest(page, proxyProfile = "profile"))
        }
        assertFailsWith<UnsupportedBrowserOption> {
            browser.asFetcher().fetch(BrowserRequest(page, headers = mapOf("X-Site" to "secret")))
        }
    }

    @Test
    fun checksWholeCombinationsAndProtectsReservedFields() {
        val mode = BrowserCapabilities(
            "test",
            proxy = ProxyCapabilities(http = true, socks5 = true, authentication = true),
            requestHeaders = true,
        )
        val request = BrowserRequest(page).apply {
            proxy {
                protocol = ProxyProtocol.SOCKS5
                host = "proxy.test"
                port = 1080
                username = "secret"
                password = "secret"
            }
        }
        val rejected = assertFailsWith<UnsupportedBrowserOption> { mode.validate(request) }
        assertFalse("secret" in rejected.message.orEmpty())
        assertFailsWith<IllegalArgumentException> { mode.validate(request.copy(proxyProfile = "name")) }
        request.proxy = null
        for (name in listOf("Proxy-Authorization", "Sec-Test", "host", "Content-Length", "bad name")) {
            assertFailsWith<IllegalArgumentException> { mode.validate(request.copy(headers = mapOf(name to "secret"))) }
        }
        assertFailsWith<IllegalArgumentException> { mode.validate(request.copy(headers = mapOf("X" to "x\r\ny"))) }
    }

    @Test
    fun descriptionsOmitUrlParametersAndFormValues() {
        val fill = BrowserStep.Fill("input", "private-value")
        val request = BrowserRequest(url = "$page?q=private-query", steps = listOf(fill))
        assertFalse("private-" in request.toString())
        assertFalse("private-" in fill.toString())
    }
}
