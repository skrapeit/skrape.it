package it.skrape.browser.moli

import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserStep
import it.skrape.browser.BrowserSupport
import it.skrape.browser.Key
import it.skrape.browser.UnsupportedBrowserAction
import it.skrape.browser.UnsupportedBrowserOption
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.isEqualTo
import strikt.assertions.isFalse

class MoliBackendTest {
    private val ready = BrowserStep.WaitFor("#ready")
    private val script = BrowserStep.JavaScript("document.title = 'rendered'")

    @Test
    fun fetchHandlesOneOptionalWaitBeforeOneOptionalScript() {
        for (steps in listOf(emptyList(), listOf(ready), listOf(script), listOf(ready, script))) {
            for (pipe in listOf(true, false)) {
                val mode = moliCapabilities(steps, supportsPipe = pipe)
                mode.validate(steps)
                expectThat(mode.navigation.status).isEqualTo(BrowserSupport.GUARANTEED)
            }
        }
    }

    @Test
    fun otherSequencesRequireThePipeAndNeverDropOrReorderActions() {
        val interactive = listOf(
            listOf(script, ready),
            listOf(script, script),
            listOf(ready, ready),
            listOf(BrowserStep.Fill("input", "value")),
            listOf(BrowserStep.Click("button")),
            listOf(BrowserStep.Press(Key.Enter)),
            listOf(ready, script, ready),
        )
        for (steps in interactive) {
            val cdp = moliCapabilities(steps, supportsPipe = true)
            cdp.validate(steps)
            expectThat(cdp.navigation.status).isEqualTo(BrowserSupport.CONDITIONAL)
            expectThrows<UnsupportedBrowserAction> { moliCapabilities(steps, supportsPipe = false).validate(steps) }
        }
    }

    @Test
    fun rejectsUnsupportedOptionsBeforeProvisioning(@TempDir directory: Path) {
        val cache = directory.resolve("cache")
        val backend = MoliBackend(cacheDirectory = cache)
        val request = BrowserRequest("http://example.test", listOf(script)).apply {
            headers { "X-Test" to "value" }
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
        if (backend.capabilities().maxWaits == null) {
            expectThrows<UnsupportedBrowserOption> { backend.render(request.copy(steps = listOf(script, ready))) }
        }
        expectThat(Files.exists(cache)).isFalse()
    }
}
