package it.skrape.browser.moli

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserTimeout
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
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE
import java.security.DigestInputStream
import java.security.MessageDigest
import java.time.Duration
import java.util.HexFormat
import java.util.zip.GZIPInputStream
import java.util.zip.ZipFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import kotlin.time.Duration.Companion.minutes

internal object MoliInstall {
    private val lock = Mutex()
    private val client by lazy {
        HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(20))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build()
    }

    @Suppress("InjectDispatcher")
    suspend fun prepare(cacheDirectory: Path?): Path {
        val release = MoliRelease.current()
        val executable = (cacheDirectory ?: defaultCache()).resolve(MOLI_VERSION)
            .resolve(release.target).resolve(release.executable)
        return withTimeoutOrNull(5.minutes) {
            lock.withLock {
                try {
                    runInterruptible(Dispatchers.IO) { install(release, executable) }
                } catch (error: IOException) {
                    currentCoroutineContext().ensureActive()
                    throw BrowserFailure("Could not provision Moli at $executable", error)
                }
            }
        } ?: throw BrowserTimeout("Moli installation timed out")
    }

    private fun install(release: MoliRelease, executable: Path): Path {
        if (executable.isRunnable()) return executable
        Files.createDirectories(executable.parent)
        FileChannel.open(executable.resolveSibling(".install.lock"), CREATE, WRITE).use { channel ->
            channel.lock().use {
                if (!executable.isRunnable()) unpack(release, executable)
            }
        }
        return executable
    }

    internal fun obtainArchive(release: MoliRelease, archive: Path, resources: ClassLoader) {
        val bundled = resources.getResourceAsStream("it/skrape/moli/$MOLI_VERSION/${release.archive}")
        if (bundled != null) {
            bundled.use { Files.copy(it, archive) }
        } else {
            val request = HttpRequest.newBuilder(URI("$RELEASES/v$MOLI_VERSION/${release.archive}")).build()
            val response = client.send(request, HttpResponse.BodyHandlers.ofFile(archive, CREATE_NEW, WRITE))
            if (response.statusCode() != HTTP_OK) {
                throw BrowserFailure("Moli $MOLI_VERSION download returned HTTP ${response.statusCode()}")
            }
        }
        // Never retry a broken bundle over the network.
        verifyMoliArchive(archive, release.sha256)
    }

    private fun unpack(release: MoliRelease, executable: Path) {
        val staging = Files.createTempDirectory(executable.parent, ".moli-")
        val archive = staging.resolve(release.archive)
        val binary = staging.resolve(release.executable)
        try {
            obtainArchive(release, archive, javaClass.classLoader)
            release.extract(archive, binary)
            if (!release.windows && !binary.toFile().setExecutable(true, true)) {
                throw BrowserFailure("Could not make the Moli binary executable")
            }
            Files.move(binary, executable, ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(binary)
            Files.deleteIfExists(archive)
            Files.deleteIfExists(staging)
        }
    }
}

internal enum class MoliRelease(val target: String, val sha256: String) {
    LinuxArm64("aarch64-unknown-linux-gnu", "aa6818bea0ee1bcd0073ad938c12be6d36574722d6676e1747fe015d2092adfb"),
    LinuxX64("x86_64-unknown-linux-gnu", "6460df5f405f6d96103b2b2794405f837f1275d42f20b2f774874b8fa20c4f0b"),
    MacArm64("aarch64-apple-darwin", "cdd3195f112fc806bf84f03d50f5abd300ebeaccd27de6e071dcd30ce53f516d"),
    MacX64("x86_64-apple-darwin", "6b79d087a2c50a7bf233d77e043ac5acecf8c1f6b360995b3e8be24d2d5212e3"),
    WindowsArm64("aarch64-pc-windows-msvc", "452ca6d928c393677689c98ae3eadefe767e5394f448ee7b4c4c80b50d4730cc"),
    WindowsX64("x86_64-pc-windows-msvc", "f530ab2f58da8f3a767a2fc4235946fb8bd6dd9bc2092897429cfe1fa6fb8c4f"),
    ;

    val windows: Boolean get() = "-windows-" in target
    val archive: String get() = "moli-$target." + if (windows) "zip" else "tar.gz"
    val executable: String get() = if (windows) "moli.exe" else "moli"
    val member: String get() = "moli-v$MOLI_VERSION-$target/$executable"

    fun extract(source: Path, binary: Path) {
        if (windows) {
            ZipFile(source.toFile()).use { zip ->
                val entry = zip.getEntry(member)?.takeUnless { it.isDirectory } ?: missingBinary()
                zip.getInputStream(entry).use { Files.copy(it, binary) }
            }
        } else {
            Files.newInputStream(source).use { input ->
                TarArchiveInputStream(GZIPInputStream(input)).use { tar ->
                    val found = generateSequence { tar.nextEntry }.any { it.isFile && it.name == member }
                    if (!found) missingBinary()
                    Files.copy(tar, binary)
                }
            }
        }
    }

    private fun missingBinary(): Nothing = throw BrowserFailure("Moli archive $archive did not contain $member")

    companion object {
        fun current(): MoliRelease = forPlatform(System.getProperty("os.name"), System.getProperty("os.arch"))

        fun forPlatform(os: String, arch: String): MoliRelease {
            val operatingSystem = os.lowercase()
            val system = when {
                operatingSystem.startsWith("mac") -> "apple-darwin"
                operatingSystem.startsWith("linux") -> "unknown-linux-gnu"
                operatingSystem.startsWith("windows") -> "pc-windows-msvc"
                else -> operatingSystem
            }
            val cpu = when (arch.lowercase()) {
                "arm64", "aarch64" -> "aarch64"
                "amd64", "x86_64" -> "x86_64"
                else -> arch
            }
            return entries.firstOrNull { it.target == "$cpu-$system" }
                ?: throw BrowserFailure("Moli has no managed binary for $os/$arch. Supply an executable.")
        }
    }
}

internal fun verifyMoliArchive(archive: Path, expectedSha256: String) {
    val digest = MessageDigest.getInstance("SHA-256")
    DigestInputStream(Files.newInputStream(archive), digest).use { it.transferTo(OutputStream.nullOutputStream()) }
    if (HexFormat.of().formatHex(digest.digest()) != expectedSha256) {
        throw BrowserFailure("Moli $MOLI_VERSION archive failed SHA-256 verification")
    }
}

internal fun Path.isRunnable(): Boolean = Files.isRegularFile(this) && Files.isExecutable(this)

private fun defaultCache(): Path = System.getenv("SKRAPE_MOLI_CACHE")?.takeIf(String::isNotBlank)?.let(Path::of)
    ?: Path.of(System.getProperty("user.home"), ".cache", "skrape.it", "moli")

internal const val MOLI_VERSION = "1.1.34"
private const val RELEASES = "https://github.com/lexmount/moli/releases/download"
private const val HTTP_OK = 200
