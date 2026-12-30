package it.skrape.browser.blood

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserTimeout
import java.io.IOException
import java.io.OutputStream
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.WRITE
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

// FileChannel.lock throws for overlapping locks in the same JVM. Keep one waiter
// queue per real cache directory, including aliases, while an install is in flight.
private class CacheLock {
    val mutex = Mutex()
    var users = 0
}

private val locks = mutableMapOf<Path, CacheLock>()

private suspend fun withCacheLock(directory: Path, install: suspend () -> Unit) {
    val lock = synchronized(locks) {
        locks.getOrPut(directory, ::CacheLock).also { it.users++ }
    }
    try {
        lock.mutex.withLock { install() }
    } finally {
        synchronized(locks) {
            if (--lock.users == 0) locks.remove(directory)
        }
    }
}

@Suppress("InjectDispatcher")
internal class BloodInstall(
    cacheDirectory: Path,
    private val offline: Boolean,
    private val release: BloodRelease = linuxArm64,
    private val timeout: Duration = 5.minutes,
) {
    val target: Path = cacheDirectory.resolve(release.version).resolve("blood-browser-linux-arm64")

    suspend fun prepare(): Path = resolve {
        verifyCache(OutputStream.nullOutputStream())
        target
    }

    // Never pass a shared, changeable cache path to the process launcher.
    suspend fun <T> withExecutable(run: suspend (Path) -> T): T {
        var copy: Path? = null
        try {
            val executable = resolve {
                val file = Files.createTempFile("skrape-blood-", ".bin")
                copy = file
                Files.newOutputStream(file).use(::verifyCache)
                file.makeExecutable()
                file
            }
            currentCoroutineContext().ensureActive()
            return run(executable)
        } finally {
            copy?.let { file ->
                withContext(NonCancellable + Dispatchers.IO) { Files.deleteIfExists(file) }
            }
        }
    }

    private suspend fun resolve(verified: () -> Path): Path = withTimeoutOrNull(timeout) {
        try {
            val missing = runInterruptible(Dispatchers.IO) { !Files.exists(target, NOFOLLOW_LINKS) }
            if (missing) {
                if (offline) throw BrowserFailure("Blood Browser is offline and missing from $target")
                val directory = runInterruptible(Dispatchers.IO) { Files.createDirectories(target.parent).toRealPath() }
                withCacheLock(directory) { runInterruptible(Dispatchers.IO) { install() } }
            }
            runInterruptible(Dispatchers.IO, block = verified)
        } catch (error: IOException) {
            currentCoroutineContext().ensureActive()
            throw BrowserFailure("Could not provision Blood Browser at $target", error)
        }
    } ?: throw BrowserTimeout("Blood Browser installation timed out")

    private fun verifyCache(output: OutputStream) {
        if (!Files.isRegularFile(target, NOFOLLOW_LINKS) || !Files.isExecutable(target)) {
            throw BrowserFailure("Expected a regular executable in the Blood Browser cache at $target")
        }
        Files.newInputStream(target, NOFOLLOW_LINKS).use { release.verify(it, output) }
    }

    private fun install() {
        val lock = target.resolveSibling(".install.lock")
        FileChannel.open(lock, CREATE, WRITE, NOFOLLOW_LINKS).use { channel ->
            channel.lock().use {
                if (!Files.exists(target, NOFOLLOW_LINKS)) download()
            }
        }
    }

    private fun download() {
        val pending = Files.createTempFile(target.parent, ".blood-", ".part")
        try {
            Files.newOutputStream(pending).use(release::download)
            pending.makeExecutable()
            Files.move(pending, target, ATOMIC_MOVE)
        } finally {
            Files.deleteIfExists(pending)
        }
    }
}

private fun Path.makeExecutable() {
    if (!toFile().setExecutable(true, true)) throw BrowserFailure("Cannot mark Blood Browser executable")
}
