package it.skrape.browser.cdp

import it.skrape.browser.BrowserRequest
import it.skrape.browser.UnsupportedBrowserOption
import it.skrape.fetcher.ProxyProtocol
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import strikt.api.expectThrows

class CdpConfigurationTest {
    @Test
    fun moliCannotUseChromiumHeaderOrAuthenticationOptions(@TempDir directory: Path) {
        val backend = CdpBackend.forMoli(directory.resolve("missing"))
        val request = BrowserRequest("https://example.test/").apply {
            headers { "X-Test" to "header" }
        }
        expectThrows<UnsupportedBrowserOption> { backend.render(request) }
        request.headers = emptyMap()
        request.proxy {
            host = "proxy.test"
            port = 8080
            username = "user"
            password = "secret"
        }
        expectThrows<UnsupportedBrowserOption> { backend.render(request) }
    }

    @Test
    fun rejectsAuthenticatedSocksAndTunnelHeadersBeforeLaunch(@TempDir directory: Path) {
        val backend = CdpBackend(directory.resolve("missing"))
        val request = BrowserRequest("https://example.test/")
        request.proxy {
            host = "proxy.test"
            port = 1080
            protocol = ProxyProtocol.SOCKS5
            username = "user"
            password = "secret"
        }
        expectThrows<UnsupportedBrowserOption> { backend.render(request) }
        request.proxy {
            host = "proxy.test"
            port = 8080
            connectHeaders { "X-Route" to "my-route" }
        }
        expectThrows<UnsupportedBrowserOption> { backend.render(request) }
    }
}
