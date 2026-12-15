package it.skrape.browser.lightpanda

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
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private fun List<BrowserStep>.usesFetch(): Boolean = isEmpty() || singleOrNull() is BrowserStep.WaitFor

/** Uses a supplied Lightpanda executable or downloads the pinned release into the user cache. */
public class LightpandaBackend @JvmOverloads constructor(
    private val executable: Path? = null,
    private val cacheDirectory: Path? = null,
) : BrowserBackend {
    override fun capabilities(steps: List<BrowserStep>): BrowserCapabilities = BrowserCapabilities(
        backend = "Lightpanda",
        actions = BrowserAction.entries.toSet(),
        navigation = NavigationCapabilities(
            if (steps.usesFetch()) BrowserSupport.GUARANTEED else BrowserSupport.UNSUPPORTED,
        ),
        proxy = ProxyCapabilities(http = true),
    )

    /** Resolves the runnable Lightpanda binary without rendering a page. */
    public suspend fun prepare(): Path {
        require(executable == null || executable.isRunnable()) {
            "Expected a runnable Lightpanda executable at $executable"
        }
        return executable ?: LightpandaInstall.prepare(cacheDirectory)
    }

    @Suppress("InjectDispatcher")
    override suspend fun render(request: BrowserRequest): BrowserSnapshot {
        val input = request.snapshot()
        input.validate()
        capabilities(input.steps).validate(input)
        val binary = prepare()
        return try {
            runInterruptible(Dispatchers.IO) {
                val wait = input.steps.singleOrNull() as? BrowserStep.WaitFor
                if (input.steps.usesFetch()) {
                    fetch(binary, input, wait?.selector)
                } else {
                    runActions(binary, input)
                }
            }
        } catch (error: IOException) {
            currentCoroutineContext().ensureActive()
            throw BrowserFailure("Could not run Lightpanda at $binary", error)
        }
    }

    private fun fetch(binary: Path, request: BrowserRequest, selector: String?): BrowserSnapshot {
        val millis = request.timeout.inWholeMilliseconds.toString()
        val args = listOf("fetch", "--json", "--dump", "html", "--wait-ms", millis) +
            if (selector == null) emptyList() else listOf("--wait-selector", selector)
        return execute(binary, request, args)
    }

    private fun runActions(binary: Path, request: BrowserRequest): BrowserSnapshot {
        val script = buildString {
            appendLine("const page = new Page();")
            appendLine("await page.goto(${jsString(request.url)}, { waitUntil: 'domcontentloaded' });")
            request.steps.forEach { step ->
                when (step) {
                    is BrowserStep.WaitFor -> appendLine("await page.waitForSelector(${jsString(step.selector)});")
                    is BrowserStep.Fill -> appendLine(
                        "await page.fill(${jsString(step.selector)}, ${jsString(step.value)});",
                    )
                    is BrowserStep.Click -> appendLine("await page.click(${jsString(step.selector)});")
                    is BrowserStep.JavaScript -> appendLine(
                        "if (await page.evaluate(${jsString(scriptExpression(step.source))}) !== 'ok') " +
                            "throw new Error('JavaScript action did not complete');",
                    )
                    is BrowserStep.Press -> appendLine("await page.press(\":focus\", ${jsString(step.key.name)});")
                }
            }
            appendLine("console.log(await page.evaluate(${jsString(SNAPSHOT_SCRIPT)}));")
        }
        return execute(binary, request, listOf("run"), script)
    }

    private fun execute(
        binary: Path,
        request: BrowserRequest,
        args: List<String>,
        script: String? = null,
    ): BrowserSnapshot {
        val directory = Files.createTempDirectory("skrape-lightpanda-")
        val stdout = directory.resolve("stdout")
        val stderr = directory.resolve("stderr")
        val stdin = directory.resolve("stdin")
        try {
            val command = buildList {
                add(binary.toAbsolutePath().toString())
                addAll(args)
                request.proxyConfig?.let { addAll(listOf("--http-proxy", it.endpoint)) }
                add(if (script == null) request.url else "-")
            }
            val builder = ProcessBuilder(command).redirectOutput(stdout.toFile()).redirectError(stderr.toFile())
            // libcurl can bypass an explicit proxy when the parent process has NO_PROXY set.
            if (request.proxyConfig != null) {
                builder.environment().remove("no_proxy")
                builder.environment().remove("NO_PROXY")
            }
            builder.environment()["LIGHTPANDA_DISABLE_TELEMETRY"] = "true"
            if (script != null) {
                Files.writeString(stdin, script)
                builder.redirectInput(stdin.toFile())
            }
            val process = builder.start()
            try {
                process.outputStream.close()
                if (!process.waitFor(request.timeout.inWholeMilliseconds, TimeUnit.MILLISECONDS)) {
                    throw BrowserTimeout("Lightpanda exceeded its process deadline")
                }
                return readResult(process.exitValue(), stdout, stderr, script != null)
            } finally {
                if (process.isAlive) {
                    process.destroyForcibly()
                    process.waitFor(1, TimeUnit.SECONDS)
                }
            }
        } finally {
            Files.deleteIfExists(stdout)
            Files.deleteIfExists(stderr)
            Files.deleteIfExists(stdin)
            Files.deleteIfExists(directory)
        }
    }
}

private fun readResult(exit: Int, stdout: Path, stderr: Path, interactive: Boolean): BrowserSnapshot {
    val output = Files.readString(stdout)
    if (exit == 0) return parseLightpandaSnapshot(output, interactive)
    var cause: IllegalArgumentException? = null
    val error = try {
        Json.parseToJsonElement(output).jsonObject["error"]?.jsonPrimitive?.contentOrNull
    } catch (failure: IllegalArgumentException) {
        cause = failure
        null
    }
    val reason = error ?: Files.readString(stderr).trim().takeLast(MAX_ERROR_LENGTH)
    throw if (reason.contains("timeout", ignoreCase = true)) {
        BrowserTimeout(reason, cause)
    } else {
        BrowserFailure("Lightpanda exited with code $exit: $reason", cause)
    }
}

internal fun parseLightpandaSnapshot(output: String, interactive: Boolean): BrowserSnapshot = try {
    val page = Json.parseToJsonElement(output).jsonObject
    if (interactive) {
        BrowserSnapshot(page.getValue("html").jsonPrimitive.content, page.getValue("url").jsonPrimitive.content)
    } else {
        val headers = page.getValue("headers").jsonArray.map { header ->
            val fields = header.jsonObject
            fields.getValue("name").jsonPrimitive.content to fields.getValue("value").jsonPrimitive.content
        }
        val url = page.getValue("url").jsonPrimitive.content
        BrowserSnapshot(
            page.getValue("content").jsonPrimitive.content,
            url,
            Navigation(page.getValue("http_status").jsonPrimitive.int, headers = headers, responseUrl = url),
        )
    }
} catch (error: IllegalArgumentException) {
    throw BrowserFailure("Lightpanda returned invalid JSON", error)
} catch (error: NoSuchElementException) {
    throw BrowserFailure("Lightpanda returned an incomplete snapshot", error)
}

private fun jsString(value: String): String = JsonPrimitive(value).toString()

private fun scriptExpression(source: String): String =
    "(function () { (function () {\n$source\n})(); return 'ok'; })()"

private const val SNAPSHOT_SCRIPT = "JSON.stringify({ html: document.documentElement.outerHTML, url: location.href })"
private const val MAX_ERROR_LENGTH = 1000
