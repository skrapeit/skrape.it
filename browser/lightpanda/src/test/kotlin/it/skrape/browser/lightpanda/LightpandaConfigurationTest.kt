package it.skrape.browser.lightpanda

import it.skrape.browser.BrowserRequest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.isFalse

class LightpandaConfigurationTest {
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
