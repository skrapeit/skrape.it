package it.skrape.browser.blood

import com.sun.net.httpserver.HttpServer
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserTimeout
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPOutputStream
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.DisabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.contains
import strikt.assertions.isEqualTo
import strikt.assertions.isFalse
import strikt.assertions.isNotNull
import strikt.assertions.isTrue
import strikt.assertions.message

@DisabledOnOs(OS.WINDOWS)
@Execution(ExecutionMode.SAME_THREAD)
class BloodInstallTest {
    @Test
    suspend fun concurrentCallersPublishOneVerifiedExecutableAndReuseItOffline(@TempDir dir: Path) {
        ReleaseServer().use { site ->
            val installs = List(12) { site.install(dir) }
            val paths = coroutineScope { installs.map { async { it.prepare() } }.awaitAll() }
            val target = installs.first().target
            expectThat(paths.distinct()).isEqualTo(listOf(target))
            expectThat(Files.isExecutable(target)).isTrue()
            expectThat(Files.readString(target)).isEqualTo(PROGRAM)
            val offline = site.install(dir, offline = true)
            expectThat(offline.prepare()).isEqualTo(target)
            offline.withExecutable { verified ->
                expectThat(verified != target).isTrue()
                Files.writeString(target, "replaced")
                expectThat(Files.readString(verified)).isEqualTo(PROGRAM)
            }
            expectThrows<BrowserFailure> { offline.withExecutable { error("must not launch") } }
                .message.isNotNull().contains("SHA-256")
            expectThat(site.hits.get()).isEqualTo(1)
        }
    }

    @Test
    suspend fun unrelatedCachesCanInstallWhileOneDownloadIsStalled(@TempDir dir: Path) {
        ReleaseServer(stall = true).use { slow ->
            ReleaseServer().use { fast ->
                coroutineScope {
                    val blocked = async { slow.install(dir.resolve("first")).prepare() }
                    try {
                        withTimeout(10.seconds) { slow.started.await() }
                        val second = fast.install(dir.resolve("second"), timeout = 3.seconds)
                        expectThat(second.prepare()).isEqualTo(second.target)
                        expectThat(blocked.isCompleted).isFalse()
                    } finally {
                        blocked.cancelAndJoin()
                    }
                }
            }
        }
    }

    @Test
    fun offlineMissAndSymbolicLinksDoNotAttemptInstallation(@TempDir dir: Path) {
        ReleaseServer().use { site ->
            val cache = dir.resolve("cache")
            val offline = site.install(cache, offline = true)
            expectThrows<BrowserFailure> { offline.prepare() }.message.isNotNull().contains("offline")
            expectThat(Files.exists(cache)).isFalse()
            Files.createDirectories(offline.target.parent)
            Files.createSymbolicLink(offline.target, dir.resolve("absent"))
            expectThrows<BrowserFailure> { site.install(cache).prepare() }
            expectThat(site.hits.get()).isEqualTo(0)
        }
    }

    @Test
    fun rejectsBadStatusCorruptArchivesAndBadExecutablesBeforePublication(@TempDir dir: Path) {
        ReleaseServer().use { site ->
            val install = site.install(dir)
            site.status = 404
            expectThrows<BrowserFailure> { install.prepare() }.message.isNotNull().contains("404")
            site.status = 200
            val archive = site.payload
            site.payload = archive + byteArrayOf(0)
            expectThrows<BrowserFailure> { install.prepare() }
            site.payload = archive.copyOf().apply { this[0] = 0 }
            expectThrows<BrowserFailure> { install.prepare() }.message.isNotNull().contains("archive failed")
            site.payload = archive
            val bad = site.install(dir, executableHash = "invalid")
            expectThrows<BrowserFailure> { bad.prepare() }.message.isNotNull().contains("executable failed")
            expectNoPublication(install)
        }
    }

    @Test
    suspend fun cancellationReleasesTheLockAndPermitsAFreshInstallation(@TempDir dir: Path) {
        ReleaseServer(stall = true).use { site ->
            val install = site.install(dir)
            coroutineScope {
                val interrupted = async { install.prepare() }
                withTimeout(10.seconds) { site.started.await() }
                interrupted.cancelAndJoin()
                expectThat(interrupted.isCancelled).isTrue()
            }
            expectNoPublication(install)
            site.resume.countDown()
            expectThat(install.prepare()).isEqualTo(install.target)
            expectThat(site.hits.get()).isEqualTo(2)
        }
    }

    @Test
    fun installationDeadlineIncludesTheResponseBody(@TempDir dir: Path) {
        ReleaseServer(stall = true).use { site ->
            val install = site.install(dir, timeout = 1.seconds)
            expectThrows<BrowserTimeout> { install.prepare() }
            expectThat(site.started.isCompleted).isTrue()
            expectNoPublication(install)
        }
    }

    @Test
    suspend fun removesThePrivateCopyWhenRenderingIsCancelled(@TempDir dir: Path) {
        ReleaseServer().use { site ->
            val install = site.install(dir)
            val path = CompletableDeferred<Path>()
            coroutineScope {
                val render = async {
                    install.withExecutable {
                        path.complete(it)
                        awaitCancellation()
                    }
                }
                val copy = withTimeout(10.seconds) { path.await() }
                expectThat(Files.isExecutable(copy)).isTrue()
                render.cancelAndJoin()
                expectThat(Files.exists(copy)).isFalse()
            }
            expectThat(Files.isExecutable(install.target)).isTrue()
        }
    }

    private fun expectNoPublication(install: BloodInstall) {
        expectThat(Files.exists(install.target)).isFalse()
        val partial = Files.list(install.target.parent).use { files ->
            files.anyMatch { it.toString().endsWith(".part") }
        }
        expectThat(partial).isFalse()
    }
}

private const val PROGRAM = "fixture executable"

private class ReleaseServer(stall: Boolean = false) : AutoCloseable {
    private val binary = PROGRAM.encodeToByteArray()
    private val archive = ByteArrayOutputStream().apply {
        GZIPOutputStream(this).use { it.write(binary) }
    }.toByteArray()
    val hits = AtomicInteger()
    val resume = CountDownLatch(if (stall) 1 else 0)
    val started = CompletableDeferred<Unit>()
    @Volatile var status = 200
    @Volatile var payload: ByteArray = archive

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/release") { exchange ->
            exchange.use {
                hits.incrementAndGet()
                exchange.sendResponseHeaders(status, 0)
                started.complete(Unit)
                resume.await(15, TimeUnit.SECONDS)
                exchange.responseBody.write(payload)
            }
        }
        start()
    }

    fun install(
        dir: Path,
        offline: Boolean = false,
        timeout: Duration = 10.seconds,
        executableHash: String = binary.hash(),
    ): BloodInstall {
        val uri = URI("http://127.0.0.1:${server.address.port}/release")
        val release = BloodRelease("test", uri, archive.size, archive.hash(), binary.size, executableHash)
        return BloodInstall(dir, offline, release, timeout)
    }

    override fun close() {
        resume.countDown()
        server.stop(0)
    }

    private fun ByteArray.hash(): String = MessageDigest.getInstance("SHA-256").digest(this).toHexString()
}
