package it.skrape.browser.lightpanda

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserStep
import it.skrape.browser.BrowserSupport
import it.skrape.browser.NavigationCapabilities
import it.skrape.browser.NavigationUnavailable
import it.skrape.browser.UnsupportedBrowserOption
import it.skrape.browser.asFetcher
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.cause
import strikt.assertions.isA
import strikt.assertions.isEqualTo
import strikt.assertions.isFalse

class LightpandaConfigurationTest {
    @Test
    fun neitherModeAcceptsCredentialsInCommandArguments(@TempDir directory: Path) {
        val backend = LightpandaBackend(cacheDirectory = directory.resolve("cache"))
        for (steps in listOf(emptyList(), listOf(BrowserStep.Click("button")))) {
            val request = BrowserRequest("https://example.test/", steps).apply {
                proxy {
                    host = "proxy.test"
                    port = 8080
                    username = "user"
                    password = "secret"
                }
            }
            expectThrows<UnsupportedBrowserOption> { backend.render(request) }
        }
        expectThat(Files.exists(directory.resolve("cache"))).isFalse()
    }

    @Test
    fun checksTheRequestedModeBeforeProvisioning(@TempDir directory: Path) {
        val backend = LightpandaBackend(directory.resolve("missing"))
        val wait = BrowserStep.WaitFor("#ready")
        val steps = listOf(wait, BrowserStep.Click("button"))
        expectThat(backend.capabilities(listOf(wait)).navigation)
            .isEqualTo(NavigationCapabilities(BrowserSupport.GUARANTEED))
        expectThat(backend.capabilities(steps).navigation)
            .isEqualTo(NavigationCapabilities(BrowserSupport.UNSUPPORTED))
        expectThrows<NavigationUnavailable> {
            backend.asFetcher().fetch(BrowserRequest("https://example.test/", steps))
        }
    }

    @Test
    fun preservesParsingErrorsAndMissingFieldsInBothModes() {
        for (interactive in listOf(true, false)) {
            expectThrows<BrowserFailure> {
                parseLightpandaSnapshot("{", interactive)
            }.cause.isA<IllegalArgumentException>()
            expectThrows<BrowserFailure> {
                parseLightpandaSnapshot("{}", interactive)
            }.cause.isA<NoSuchElementException>()
        }
    }

    @Test
    fun explicitExecutableDoesNotFallBackToADownload(@TempDir directory: Path) {
        val cache = directory.resolve("cache")
        val backend = LightpandaBackend(directory.resolve("missing"), cache)
        expectThrows<IllegalArgumentException> {
            backend.render(BrowserRequest("http://example.test/"))
        }
        expectThat(Files.exists(cache)).isFalse()
    }
}
