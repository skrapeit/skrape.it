package it.skrape.browser.moli

import it.skrape.browser.BrowserAction
import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserCapabilities
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.BrowserStep
import it.skrape.browser.BrowserSupport
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.Navigation
import it.skrape.browser.NavigationCapabilities
import it.skrape.browser.ProxyCapabilities
import it.skrape.browser.validate
import java.io.IOException
import java.nio.file.Path
import java.util.concurrent.TimeUnit.MILLISECONDS
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Renders HTML with Moli, with an optional CSS selector wait before taking the snapshot. */
public class MoliFetchBackend @JvmOverloads constructor(
    private val executable: Path? = null,
    private val cacheDirectory: Path? = null,
) : BrowserBackend {
    override fun capabilities(steps: List<BrowserStep>): BrowserCapabilities = BrowserCapabilities(
        backend = "Moli Fetch",
        actions = setOf(BrowserAction.WAIT_FOR),
        maxWaits = 1,
        navigation = NavigationCapabilities(BrowserSupport.GUARANTEED),
        proxy = ProxyCapabilities(http = true, socks5 = true),
    )

    /** Resolves the supplied executable or installs the pinned Moli release in the cache. */
    public suspend fun prepare(): Path {
        require(executable == null || executable.isRunnable()) { "Expected a runnable Moli executable at $executable" }
        return executable ?: MoliInstall.prepare(cacheDirectory)
    }

    override suspend fun render(request: BrowserRequest): BrowserSnapshot {
        val input = request.snapshot()
        input.validate()
        capabilities(input.steps).validate(input)
        return renderFetch(input)
    }

    internal suspend fun renderFetch(input: BrowserRequest): BrowserSnapshot {
        val selector = (input.steps.firstOrNull() as? BrowserStep.WaitFor)?.selector
        val script = (input.steps.lastOrNull() as? BrowserStep.JavaScript)?.source
        val binary = prepare()
        val command = buildList {
            add(binary.toAbsolutePath().toString())
            addAll(listOf("fetch", "--dump", "json", "--wait", "domcontentloaded", "--redirect-wait-ms", "0"))
            add("--timeout-ms")
            add(input.timeout.inWholeMilliseconds.toString())
            input.proxyConfig?.let { addAll(listOf("--http-proxy", it.endpoint)) }
            if (selector != null) {
                add("--wait-selector")
                add(selector)
            }
            if (script != null) addAll(listOf("--eval-file", "-"))
            add(input.url)
        }

        return withTimeoutOrNull(input.timeout) {
            try {
                execute(command, input.proxyConfig != null, script)
            } catch (error: IOException) {
                currentCoroutineContext().ensureActive()
                throw BrowserFailure("Could not run Moli from $binary", error)
            }
        } ?: throw BrowserTimeout("Moli fetch exceeded the request deadline")
    }
}

@Suppress("InjectDispatcher")
private suspend fun execute(
    command: List<String>,
    proxied: Boolean,
    script: String?,
): BrowserSnapshot = withContext(Dispatchers.IO) {
    val builder = ProcessBuilder(command)
    if (proxied) {
        builder.environment().remove("no_proxy")
        builder.environment().remove("NO_PROXY")
    }
    val process = builder.start()
    try {
        // Drain both pipes while Moli runs. Windows can keep redirected files locked after a timeout.
        val stdout = async { process.inputStream.bufferedReader().use { it.readText() } }
        val stderr = async { process.errorStream.bufferedReader().use { it.readText() } }
        // Keep scripts out of argv and let the waiting coroutine kill the process even if stdin blocks.
        if (script == null) process.outputStream.close() else launch {
            process.outputStream.bufferedWriter().use { writer ->
                writer.write("(async () => {\n$script\n})()")
            }
        }
        val exit = runInterruptible { process.waitFor() }
        if (exit != 0) {
            val reason = stderr.await().trim().lineSequence().lastOrNull().orEmpty()
            if (reason.contains("timed out", ignoreCase = true)) throw BrowserTimeout(reason)
            throw BrowserFailure("Moli fetch exited with code $exit: $reason")
        }
        parseMoliSnapshot(stdout.await())
    } finally {
        if (process.isAlive) {
            process.destroyForcibly()
            process.waitFor(PROCESS_CLEANUP_MILLIS, MILLISECONDS)
        }
    }
}

internal fun parseMoliSnapshot(output: String): BrowserSnapshot = try {
    val result = Json.parseToJsonElement(output).jsonObject
    val html = result.getValue("html").jsonPrimitive.contentOrNull
        ?: throw BrowserFailure("Moli fetch returned a non-HTML response")
    val url = result.getValue("final_url").jsonPrimitive.content
    val headers = result.getValue("headers").jsonArray.map { header ->
        val fields = header.jsonObject
        fields.getValue("name").jsonPrimitive.content to fields.getValue("value").jsonPrimitive.content
    }
    val navigation = Navigation(result.getValue("status").jsonPrimitive.int, headers = headers, responseUrl = url)
    BrowserSnapshot(html, url, navigation)
} catch (error: IllegalArgumentException) {
    throw BrowserFailure("Moli fetch returned invalid JSON", error)
} catch (error: NoSuchElementException) {
    throw BrowserFailure("Moli fetch returned an incomplete snapshot", error)
}

private const val PROCESS_CLEANUP_MILLIS = 1_000L
