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
    LinuxArm64("lightpanda-aarch64-linux", "9f43f78b8737c4ac37b031a48b2943a9d81680a2c54bdca91d3db21517a981c8"),
    LinuxX64("lightpanda-x86_64-linux", "7352e539aa1e2f86355a1e29f07c93f39567302f183f0bc2ec36ffc6f1792eaa"),
    MacArm64("lightpanda-aarch64-macos", "578eb55965017feace732b29dbdab4071cddaadb2b6c45e38a0b86421044f774"),
    MacX64("lightpanda-x86_64-macos", "33569afbbd53eeea26f883abdc8e5de454620e2f84ed3fac43fcfd88dcf6ea00"),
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

private const val VERSION = "1.0.8"
private const val RELEASES = "https://github.com/lightpanda-io/browser/releases/download"
private const val HTTP_OK = 200
private val CONNECT_TIMEOUT = Duration.ofSeconds(20)
