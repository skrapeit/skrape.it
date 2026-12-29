package it.skrape.consumer

import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserFailure
import it.skrape.browser.blood.BloodBrowserBackend
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.isEqualTo
import strikt.assertions.isFalse

class PublishedBloodTest {
    @Test
    suspend fun resolvesAnExplicitPathWithoutInstallingTheRuntime(@TempDir dir: Path) {
        val bin = Path.of(System.getProperty("java.home"), "bin")
        val supplied = listOf("java", "java.exe").map { bin.resolve(it) }.first { Files.isRegularFile(it) }
        val cache = dir.resolve("empty")
        val adapter = BloodBrowserBackend(executable = supplied, cacheDirectory = cache)
        val browser: BrowserBackend = adapter
        expectThat(browser.capabilities(emptyList()).backend).isEqualTo("Blood Browser CDP")
        expectThat(adapter.prepare()).isEqualTo(supplied)
        expectThrows<BrowserFailure> { BloodBrowserBackend(cacheDirectory = cache, offline = true).prepare() }
        expectThat(Files.exists(cache)).isFalse()
    }
}
