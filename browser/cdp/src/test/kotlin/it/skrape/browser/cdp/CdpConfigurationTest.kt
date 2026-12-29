package it.skrape.browser.cdp

import it.skrape.browser.BrowserAction
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSupport
import it.skrape.browser.UnsupportedBrowserOption
import it.skrape.fetcher.ProxyProtocol
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.api.condition.DisabledOnOs
import org.junit.jupiter.api.condition.OS
import java.nio.file.Files
import java.nio.file.Path
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.contains
import strikt.assertions.isEqualTo
import strikt.assertions.isFalse
import strikt.assertions.isNotNull
import strikt.assertions.isTrue
import strikt.assertions.message

class CdpConfigurationTest {
    @Test
    fun keepsChromiumAsTheDefaultAndRejectsUnqualifiedBloodOptions(@TempDir directory: Path) {
        val path = directory.resolve("missing browser")
        val chromium = CdpBackend(executable = path)
        val blood = CdpBackend.blood(executable = path)
        val capabilities = blood.capabilities(emptyList())
        expectThat(capabilities.backend).isEqualTo("Blood Browser CDP")
        expectThat(capabilities.actions).isEqualTo(setOf(
            BrowserAction.WAIT_FOR, BrowserAction.CLICK, BrowserAction.FILL, BrowserAction.PRESS,
            BrowserAction.JAVASCRIPT,
        ))
        expectThat(capabilities.navigation.status).isEqualTo(BrowserSupport.CONDITIONAL)
        expectThat(capabilities.requestHeaders).isTrue()
        expectThat(capabilities.proxy.authentication).isTrue()
        expectThat(capabilities.proxy.socks5).isFalse()
        expectThat(chromium.capabilities(emptyList()).backend).isEqualTo("Chromium CDP")
        expectThat(chromium.capabilities(emptyList()).proxy.socks5).isTrue()

        val request = BrowserRequest("https://example.test/")
        expectThrows<IllegalArgumentException> { blood.render(request) }.message.isNotNull().contains("Blood Browser")
        expectThrows<IllegalArgumentException> { chromium.render(request) }.message.isNotNull().contains("Chromium")
        request.proxy {
            host = "proxy.test"
            port = 1080
            protocol = ProxyProtocol.SOCKS5
        }
        expectThrows<UnsupportedBrowserOption> { blood.render(request) }.message.isNotNull().contains("Blood Browser")
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    fun launchesTheSuppliedPathOnceWithAPrivatePipeAndCleansUpAfterFailure(@TempDir directory: Path) {
        val executable = directory.resolve("local browser")
        Files.writeString(executable, """
            #!/bin/sh
            printf '%s\n' "$@" >> "$0.args"
        """.trimIndent())
        check(executable.toFile().setExecutable(true))
        val request = BrowserRequest("https://example.test/")
        expectThrows<BrowserFailure> { CdpBackend.blood(executable).render(request) }
            .message.isNotNull().contains("Blood Browser")
        val flags = Files.readAllLines(Path.of("$executable.args"))
        expectThat(flags.count { it == "--remote-debugging-pipe" }).isEqualTo(1)
        expectThat(flags.none { it.startsWith("--remote-debugging-port") }).isTrue()
        val profile = flags.single { it.startsWith("--user-data-dir=") }.substringAfter('=')
        expectThat(Files.exists(Path.of(profile))).isFalse()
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
