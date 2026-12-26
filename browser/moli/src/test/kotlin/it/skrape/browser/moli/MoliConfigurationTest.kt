package it.skrape.browser.moli

import it.skrape.browser.BrowserAction
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserStep
import it.skrape.browser.BrowserSupport
import it.skrape.browser.NavigationCapabilities
import it.skrape.browser.UnsupportedBrowserAction
import it.skrape.browser.UnsupportedBrowserOption
import java.net.URLClassLoader
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.isEqualTo
import strikt.assertions.isFalse

class MoliConfigurationTest {
    @Test
    fun rejectsProxySecretsBeforeProvisioning(@TempDir directory: Path) {
        val cache = directory.resolve("cache")
        val backend = MoliFetchBackend(cacheDirectory = cache)
        val request = BrowserRequest("https://example.test/").apply {
            proxy {
                host = "proxy.test"
                port = 8080
                username = "user"
                password = "secret"
            }
        }
        expectThrows<UnsupportedBrowserOption> { backend.render(request) }
        expectThat(Files.exists(cache)).isFalse()
    }

    @ParameterizedTest
    @CsvSource(
        "Linux, aarch64, moli-aarch64-unknown-linux-gnu.tar.gz",
        "Linux, amd64, moli-x86_64-unknown-linux-gnu.tar.gz",
        "Mac OS X, aarch64, moli-aarch64-apple-darwin.tar.gz",
        "Mac OS X, x86_64, moli-x86_64-apple-darwin.tar.gz",
        "Windows 11, arm64, moli-aarch64-pc-windows-msvc.zip",
        "Windows 11, amd64, moli-x86_64-pc-windows-msvc.zip",
    )
    fun selectsPublishedArchive(os: String, arch: String, archive: String) {
        expectThat(MoliRelease.forPlatform(os, arch).archive).isEqualTo(archive)
    }

    @Test
    fun rejectsAnUnsupportedPlatform() {
        expectThrows<BrowserFailure> { MoliRelease.forPlatform("Linux", "riscv64") }
    }

    @Test
    fun explicitExecutableDoesNotFallBackToADownload(@TempDir directory: Path) {
        val cache = directory.resolve("cache")
        val backend = MoliFetchBackend(directory.resolve("missing"), cache)
        expectThrows<IllegalArgumentException> { backend.prepare() }
        expectThat(Files.exists(cache)).isFalse()
    }

    @Test
    fun rejectsUnsupportedActionsBeforeProvisioning(@TempDir directory: Path) {
        val cache = directory.resolve("cache")
        val backend = MoliFetchBackend(cacheDirectory = cache)
        expectThat(backend.capabilities().actions).isEqualTo(setOf(BrowserAction.WAIT_FOR))
        expectThat(backend.capabilities().maxWaits).isEqualTo(1)
        expectThat(backend.capabilities().navigation)
            .isEqualTo(NavigationCapabilities(BrowserSupport.GUARANTEED))
        val requests = listOf(
            listOf(BrowserStep.Click("button")),
            listOf(BrowserStep.WaitFor("#first"), BrowserStep.WaitFor("#second")),
        )
        requests.forEach { steps ->
            expectThrows<UnsupportedBrowserAction> {
                backend.render(BrowserRequest("http://example.test/", steps))
            }
        }
        expectThat(Files.exists(cache)).isFalse()
    }

    @ParameterizedTest
    @ValueSource(strings = ["MacArm64", "WindowsX64"])
    fun extractsTheExpectedBinary(releaseName: String, @TempDir directory: Path) {
        val release = MoliRelease.valueOf(releaseName)
        val source = directory.resolve(release.archive)
        val expected = "binary contents"
        val bytes = expected.encodeToByteArray()
        if (release.windows) {
            ZipOutputStream(Files.newOutputStream(source)).use { zip ->
                zip.putNextEntry(ZipEntry(release.member))
                zip.write(bytes)
                zip.closeEntry()
            }
        } else {
            TarArchiveOutputStream(GZIPOutputStream(Files.newOutputStream(source))).use { tar ->
                val entry = TarArchiveEntry(release.member).apply { size = bytes.size.toLong() }
                tar.putArchiveEntry(entry)
                tar.write(bytes)
                tar.closeArchiveEntry()
            }
        }
        val binary = directory.resolve(release.executable)
        release.extract(source, binary)
        expectThat(Files.readString(binary)).isEqualTo(expected)
    }

    @Test
    fun rejectsADamagedBundledArchiveWithoutDownloading(@TempDir directory: Path) {
        val release = MoliRelease.MacArm64
        val resources = Files.createDirectories(directory.resolve("it/skrape/moli/$MOLI_VERSION"))
        Files.writeString(resources.resolve(release.archive), "truncated")
        val archive = directory.resolve(release.archive)
        URLClassLoader(arrayOf(directory.toUri().toURL()), null).use { loader ->
            expectThrows<BrowserFailure> { MoliInstall.obtainArchive(release, archive, loader) }
        }
        expectThat(Files.readString(archive)).isEqualTo("truncated")
    }

    @Test
    fun verifiesTheCompleteArchive(@TempDir directory: Path) {
        val archive = Files.writeString(directory.resolve("archive"), "hello")
        val hash = "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824"
        verifyMoliArchive(archive, hash)
        Files.writeString(archive, "modified")
        expectThrows<BrowserFailure> { verifyMoliArchive(archive, hash) }
    }

    @Test
    fun preservesNavigationAndRepeatedHeaders() {
        val page = parseMoliSnapshot("""
            {
              "final_url": "https://example.test/final", "status": 418, "html": "<p>ready</p>",
              "headers": [
                {"name": "set-cookie", "value": "first=one; Path=/"},
                {"name": "set-cookie", "value": "second=two; Path=/"}
              ]
            }
        """.trimIndent())
        val navigation = checkNotNull(page.navigation)
        expectThat(page.url).isEqualTo("https://example.test/final")
        expectThat(navigation.responseUrl).isEqualTo(page.url)
        expectThat(navigation.status).isEqualTo(418)
        expectThat(page.html).isEqualTo("<p>ready</p>")
        expectThat(navigation.cookiesFor(page.url).map { it.name }).isEqualTo(listOf("first", "second"))
        expectThat(navigation.headers.size).isEqualTo(2)
    }

    @Test
    fun reportsInvalidOrNonHtmlOutput() {
        listOf("", "{}", """{"html":null}""").forEach { output ->
            expectThrows<BrowserFailure> { parseMoliSnapshot(output) }
        }
    }
}
