package it.skrape.browser.lightpanda

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserTimeout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.io.OutputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.TRUNCATE_EXISTING
import java.nio.file.StandardOpenOption.WRITE
import java.security.DigestInputStream
import java.security.MessageDigest
import java.time.Duration
import java.util.HexFormat
import kotlin.time.Duration.Companion.minutes

internal object LightpandaInstall {
    private val lock = Mutex()
    private val client by lazy {
        HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).followRedirects(HttpClient.Redirect.NORMAL).build()
    }

    @Suppress("InjectDispatcher")
    suspend fun prepare(cacheDirectory: Path?): Path {
        val release = LightpandaRelease.current()
        val executable = (cacheDirectory ?: defaultCache()).resolve(VERSION).resolve(release.asset)
        return withTimeoutOrNull(5.minutes) {
            lock.withLock {
                try {
                    runInterruptible(Dispatchers.IO) { install(release, executable) }
                } catch (error: IOException) {
                    currentCoroutineContext().ensureActive()
                    throw BrowserFailure("Could not provision Lightpanda at $executable", error)
                }
            }
        } ?: throw BrowserTimeout("Lightpanda installation timed out")
    }

    private fun install(release: LightpandaRelease, executable: Path): Path {
        if (executable.isRunnable()) return executable
        Files.createDirectories(executable.parent)
        val lockFile = executable.resolveSibling(".${release.asset}.lock")
        FileChannel.open(lockFile, CREATE, WRITE).use { channel ->
            channel.lock().use {
                if (!executable.isRunnable()) download(release, executable)
            }
        }
        return executable
    }

    private fun download(release: LightpandaRelease, executable: Path) {
        val temporary = Files.createTempFile(executable.parent, ".lightpanda-", ".part")
        try {
            val request = HttpRequest.newBuilder(URI("$RELEASES/$VERSION/${release.asset}")).build()
            val response = client.send(request, HttpResponse.BodyHandlers.ofFile(temporary, WRITE, TRUNCATE_EXISTING))
            if (response.statusCode() != HTTP_OK) {
                throw BrowserFailure("Lightpanda $VERSION download returned HTTP ${response.statusCode()}")
            }
            requireVerifiedBinary(temporary, release.sha256)
            Files.move(temporary, executable, ATOMIC_MOVE)
        } finally {
            Files.deleteIfExists(temporary)
        }
    }
}

private fun requireVerifiedBinary(binary: Path, expectedSha256: String) {
    val digest = MessageDigest.getInstance("SHA-256")
    DigestInputStream(Files.newInputStream(binary), digest).use { it.transferTo(OutputStream.nullOutputStream()) }
    if (HexFormat.of().formatHex(digest.digest()) != expectedSha256) {
        throw BrowserFailure("Lightpanda $VERSION download failed SHA-256 verification")
    }
    if (!binary.toFile().setExecutable(true, true)) {
        throw BrowserFailure("Could not make the downloaded Lightpanda binary executable")
    }
}

internal fun Path.isRunnable(): Boolean = Files.isRegularFile(this) && Files.isExecutable(this)

private fun defaultCache(): Path = System.getenv("SKRAPE_LIGHTPANDA_CACHE")?.takeIf(String::isNotBlank)?.let(Path::of)
    ?: Path.of(System.getProperty("user.home"), ".cache", "skrape.it", "lightpanda")

private enum class LightpandaRelease(val asset: String, val sha256: String) {
    LinuxArm64("lightpanda-aarch64-linux", "ab128c4ee3e4892781be117f0c1efe7ba00b71922fd12e507568ab4f48610511"),
    LinuxX64("lightpanda-x86_64-linux", "955491863b0eec8c92a2093697205d331a8944174965ba3f772c67492e3a4d16"),
    MacArm64("lightpanda-aarch64-macos", "5dd68481f143d373bde21e1d7c567b39e36d962ed8acddf95f6992cfceafbbbc"),
    MacX64("lightpanda-x86_64-macos", "05ba7d318741790d641da23f942c8e1ed8ddf5e4e4c29888584d39d6c2e4877c"),
    ;

    companion object {
        fun current(): LightpandaRelease {
            val os = System.getProperty("os.name").lowercase()
            val arch = System.getProperty("os.arch").lowercase()
            val system = when {
                os.startsWith("mac") -> "macos"
                os.startsWith("linux") -> "linux"
                else -> os
            }
            val cpu = when (arch) {
                "arm64", "aarch64" -> "aarch64"
                "amd64", "x86_64" -> "x86_64"
                else -> arch
            }
            return entries.firstOrNull { it.asset == "lightpanda-$cpu-$system" }
                ?: throw BrowserFailure("Lightpanda has no managed binary for $os/$arch. Supply an executable.")
        }
    }
}

private const val VERSION = "1.0.7"
private const val RELEASES = "https://github.com/lightpanda-io/browser/releases/download"
private const val HTTP_OK = 200
private val CONNECT_TIMEOUT = Duration.ofSeconds(20)
