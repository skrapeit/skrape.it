package it.skrape.browser.blood

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.UnsupportedBrowserOption
import it.skrape.browser.cdp.CdpBackend
import it.skrape.fetcher.ProxyProtocol
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.contains
import strikt.assertions.isEqualTo
import strikt.assertions.isFalse
import strikt.assertions.isNotNull
import strikt.assertions.message

class BloodConfigurationTest {
    @Test
    fun rejectsInvalidRequestsAndUnsupportedRoutesBeforeInstallation(@TempDir directory: Path) {
        val cache = directory.resolve("cache")
        val backend = BloodBrowserBackend(cacheDirectory = cache)
        expectThat(backend.capabilities(emptyList())).isEqualTo(CdpBackend.blood(cache).capabilities(emptyList()))
        expectThrows<IllegalArgumentException> { backend.render(BrowserRequest("")) }
        val request = BrowserRequest("https://example.test/").apply {
            proxy {
                host = "proxy.test"
                port = 1080
                protocol = ProxyProtocol.SOCKS5
            }
        }
        expectThrows<UnsupportedBrowserOption> { backend.render(request) }
        expectThat(Files.exists(cache)).isFalse()
    }

    @Test
    suspend fun aSuppliedPathNeverFallsBackToTheCache(@TempDir directory: Path) {
        val cache = directory.resolve("cache")
        val bin = Path.of(System.getProperty("java.home"), "bin")
        val path = listOf("java", "java.exe").map { bin.resolve(it) }.first { Files.isRegularFile(it) }
        val backend = BloodBrowserBackend(executable = path, cacheDirectory = cache, offline = true)
        expectThat(backend.prepare()).isEqualTo(path)
        val missing = BloodBrowserBackend(directory.resolve("missing"), cache)
        expectThrows<IllegalArgumentException> { missing.render(BrowserRequest("https://example.test/")) }
        expectThat(Files.exists(cache)).isFalse()
    }

    @Test
    fun unsupportedHostsNeverSelectAnotherBinary() {
        for (cpu in listOf("aarch64", "arm64")) requireBloodPlatform("Linux", cpu)
        for ((os, arch) in listOf("Linux" to "amd64", "Mac OS X" to "aarch64", "Windows" to "arm64")) {
            expectThrows<BrowserFailure> { requireBloodPlatform(os, arch) }
                .message.isNotNull().contains("Linux ARM64")
        }
    }
}
