package it.skrape.browser.lightpanda

import it.skrape.browser.BrowserRequest
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class LightpandaConfigurationTest {
    @Test
    fun explicitExecutableDoesNotFallBackToADownload(@TempDir directory: Path) {
        val cache = directory.resolve("cache")
        val backend = LightpandaBackend(directory.resolve("missing"), cache)
        assertThrows<IllegalArgumentException> {
            runBlocking { backend.render(BrowserRequest("http://example.test/")) }
        }
        assertFalse(Files.exists(cache))
    }
}
