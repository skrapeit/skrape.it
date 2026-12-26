package it.skrape.browser.cdp

import it.skrape.browser.BrowserAction
import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserCapabilities
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.BrowserStep
import it.skrape.browser.BrowserSupport
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.NavigationCapabilities
import it.skrape.browser.ProxyCapabilities
import it.skrape.browser.validate
import it.skrape.fetcher.requestTimeoutMillis
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.io.path.isExecutable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Controls a browser over its private DevTools pipe on Linux and macOS. */
public class CdpBackend private constructor(private val executable: Path, private val moli: Boolean) : BrowserBackend {
    /** Starts a supplied Chromium executable with a fresh profile for each render. */
    public constructor(executable: Path) : this(executable, moli = false)

    public companion object {
        /** Starts a supplied Moli executable in CDP server mode with lazy layout for pointer input. */
        public fun forMoli(executable: Path): CdpBackend = CdpBackend(executable, moli = true)
    }

    override fun capabilities(steps: List<BrowserStep>): BrowserCapabilities = BrowserCapabilities(
        backend = if (moli) "Moli CDP" else "Chromium CDP",
        actions = BrowserAction.entries.toSet(),
        navigation = NavigationCapabilities(BrowserSupport.CONDITIONAL),
        proxy = ProxyCapabilities(http = true, authentication = !moli, socks5 = true),
        requestHeaders = !moli,
    )

    @Suppress("InjectDispatcher")
    override suspend fun render(request: BrowserRequest): BrowserSnapshot {
        val input = request.snapshot()
        input.validate()
        capabilities(input.steps).validate(input)
        require(Files.isRegularFile(executable) && executable.isExecutable()) {
            "Expected a runnable browser executable at $executable"
        }
        return try {
            withContext(Dispatchers.IO) { renderInProcess(input) }
        } catch (error: TimeoutException) {
            currentCoroutineContext().ensureActive()
            throw BrowserTimeout("CDP command timed out", error)
        } catch (error: IOException) {
            currentCoroutineContext().ensureActive()
            throw BrowserFailure("Could not run browser at $executable", error)
        }
    }

    private suspend fun renderInProcess(request: BrowserRequest): BrowserSnapshot {
        val deadline = Deadline(requestTimeoutMillis(request.timeout))
        val profile = Files.createTempDirectory("skrape-cdp-")
        val log = if (request.proxyConfig?.username == null && request.headers.isEmpty()) {
            profile.resolve("browser.log")
        } else null
        try {
            val browser = processBuilder(profile, request.proxyConfig?.endpoint)
                .redirectError(log?.let { ProcessBuilder.Redirect.to(it.toFile()) } ?: ProcessBuilder.Redirect.DISCARD)
                .start()
            try {
                return CdpConnection(browser, deadline).use { connection ->
                    connection.renderPage(request, deadline, if (moli) Engine.MOLI else Engine.CHROMIUM)
                }
            } finally {
                stop(browser)
            }
        } catch (error: BrowserFailure) {
            if (log == null) throw error
            val detail = Files.readString(log).lineSequence().firstOrNull()
            throw BrowserFailure(listOfNotNull(error.message, detail).joinToString(" | "), error)
        } finally {
            Files.walk(profile).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists) }
        }
    }

    private fun processBuilder(profile: Path, proxy: String?): ProcessBuilder {
        // Keep the command fixed and pass the executable and all arguments through "$@".
        val builder = ProcessBuilder(
            "/bin/sh", "-c", """exec "$@" 3<&0 4>&1 </dev/null >&2""", "skrape-cdp",
            executable.toAbsolutePath().toString(),
        )
        val args = builder.command()
        if (moli) {
            args.addAll(listOf("serve", "--remote-debugging-pipe", "--lazy"))
            if (proxy != null) {
                args.addAll(listOf("--http-proxy", proxy))
                builder.environment().remove("no_proxy")
                builder.environment().remove("NO_PROXY")
            }
        } else {
            args.addAll(listOf("--headless", "--user-data-dir=$profile", "--remote-debugging-pipe"))
            args.add("--disable-dev-shm-usage")
            // Chromium would otherwise send requests to local destinations directly.
            if (proxy != null) args.addAll(listOf("--proxy-server=$proxy", "--proxy-bypass-list=<-loopback>"))
            args.add("about:blank")
        }
        return builder
    }

    private fun stop(browser: Process) {
        browser.destroy()
        try {
            browser.waitFor(1, TimeUnit.SECONDS)
        } finally {
            if (browser.isAlive) {
                browser.descendants().use { children -> children.forEach(ProcessHandle::destroyForcibly) }
                browser.destroyForcibly()
                browser.waitFor(1, TimeUnit.SECONDS)
            }
        }
    }
}
