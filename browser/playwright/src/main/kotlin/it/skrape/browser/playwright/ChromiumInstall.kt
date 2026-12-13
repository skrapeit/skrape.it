package it.skrape.browser.playwright

import com.microsoft.playwright.impl.driver.Driver
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserTimeout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.minutes

internal const val SKIP_BROWSER_DOWNLOAD = "PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD"

internal object ChromiumInstall {
    private val lock = Mutex()
    private var ready = false

    @Suppress("InjectDispatcher")
    suspend fun prepare() {
        val complete = withTimeoutOrNull(5.minutes) {
            lock.withLock {
                if (!ready) {
                    runInterruptible(Dispatchers.IO) { install() }
                    ready = true
                }
            }
        }
        if (complete == null) throw BrowserTimeout("Chromium installation timed out")
    }

    private fun install() {
        val log = Files.createTempFile("skrape-chromium-", ".log")
        try {
            val builder = installerProcess()
            val process = builder.redirectErrorStream(true).redirectOutput(log.toFile()).start()
            try {
                if (process.waitFor() != 0) {
                    throw BrowserFailure("Chromium installation failed: " + Files.readString(log).takeLast(LOG_TAIL))
                }
            } finally {
                if (process.isAlive) {
                    process.descendants().use { children -> children.forEach(ProcessHandle::destroyForcibly) }
                    process.destroyForcibly()
                    process.waitFor(1, TimeUnit.SECONDS)
                }
            }
        } catch (error: IOException) {
            throw BrowserFailure("Could not install the Playwright Chromium runtime", error)
        } finally {
            Files.deleteIfExists(log)
        }
    }
}

@Suppress("TooGenericExceptionCaught")
private fun installerProcess(): ProcessBuilder = try {
    // Use the entry point behind Playwright's CLI without the CLI's System.exit call.
    Driver.ensureDriverInstalled(emptyMap(), false).createProcessBuilder().apply {
        command().addAll(listOf("install", "--only-shell", "--no-remove", "chromium"))
    }
} catch (error: RuntimeException) {
    throw BrowserFailure("Could not unpack the bundled Playwright driver", error)
}

internal fun automaticChromiumDownloadAllowed(): Boolean =
    System.getenv(SKIP_BROWSER_DOWNLOAD).orEmpty().lowercase() in setOf("", "0", "false")

private const val LOG_TAIL = 1_000
