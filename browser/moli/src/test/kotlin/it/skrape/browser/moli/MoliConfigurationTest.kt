package it.skrape.browser.moli

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserStep
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

class MoliConfigurationTest {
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
        assertEquals(archive, MoliRelease.forPlatform(os, arch).archive)
    }

    @Test
    fun rejectsAnUnsupportedPlatform() {
        assertThrows<BrowserFailure> { MoliRelease.forPlatform("Linux", "riscv64") }
    }

    @Test
    fun explicitExecutableDoesNotFallBackToADownload(@TempDir directory: Path) {
        val cache = directory.resolve("cache")
        val backend = MoliFetchBackend(directory.resolve("missing"), cache)
        assertThrows<IllegalArgumentException> { runBlocking { backend.prepare() } }
        assertFalse(Files.exists(cache))
    }

    @Test
    fun rejectsUnsupportedActionsBeforeProvisioning(@TempDir directory: Path) {
        val cache = directory.resolve("cache")
        val backend = MoliFetchBackend(cacheDirectory = cache)
        val requests = listOf(
            listOf(BrowserStep.Click("button")),
            listOf(BrowserStep.WaitFor("#first"), BrowserStep.WaitFor("#second")),
        )
        requests.forEach { steps ->
            assertThrows<UnsupportedOperationException> {
                runBlocking { backend.render(BrowserRequest("http://example.test/", steps)) }
            }
        }
        assertFalse(Files.exists(cache))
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
        assertEquals(expected, Files.readString(binary))
    }

    @Test
    fun verifiesTheCompleteArchive(@TempDir directory: Path) {
        val archive = Files.writeString(directory.resolve("archive"), "hello")
        val hash = "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824"
        verifyMoliArchive(archive, hash)
        Files.writeString(archive, "modified")
        assertThrows<BrowserFailure> { verifyMoliArchive(archive, hash) }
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
        assertEquals("https://example.test/final", page.url)
        assertEquals(page.url, navigation.responseUrl)
        assertEquals(418, navigation.status)
        assertEquals("<p>ready</p>", page.html)
        assertEquals(listOf("first", "second"), navigation.cookiesFor(page.url).map { it.name })
        assertEquals(2, navigation.headers.size)
    }

    @Test
    fun reportsInvalidOrNonHtmlOutput() {
        listOf("", "{}", """{"html":null}""").forEach { output ->
            assertThrows<BrowserFailure> { parseMoliSnapshot(output) }
        }
    }
}
