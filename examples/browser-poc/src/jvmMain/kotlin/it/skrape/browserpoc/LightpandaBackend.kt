package it.skrape.browserpoc

import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.BrowserStep
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.Navigation
import it.skrape.browser.skrape
import it.skrape.browser.validate
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.io.path.isExecutable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class LightpandaBackend(private val executable: Path) : BrowserBackend {
    override suspend fun render(request: BrowserRequest): BrowserSnapshot = runInterruptible(Dispatchers.IO) {
        request.validate()
        require(executable.isExecutable()) { "Set SKRAPE_LIGHTPANDA to an executable Lightpanda binary" }
        val waitFor = request.steps.singleOrNull() as? BrowserStep.WaitFor
        if (request.steps.isEmpty() || waitFor != null) {
            fetch(request, waitFor?.selector)
        } else {
            runActions(request)
        }
    }

    private fun fetch(request: BrowserRequest, selector: String?): BrowserSnapshot {
        val args = listOf("fetch", "--json", "--dump", "html", "--wait-ms", request.timeoutMillis.toString()) +
            if (selector == null) emptyList() else listOf("--wait-selector", selector)
        val output = execute(request, args + request.url)
        val page = Json.parseToJsonElement(output).jsonObject
        val headers = page.getValue("headers").jsonArray.map { header ->
            val fields = header.jsonObject
            fields.getValue("name").jsonPrimitive.content to fields.getValue("value").jsonPrimitive.content
        }
        return BrowserSnapshot(
            page.getValue("content").jsonPrimitive.content,
            page.getValue("url").jsonPrimitive.content,
            Navigation(page.getValue("http_status").jsonPrimitive.int, headers = headers),
        )
    }

    private fun runActions(request: BrowserRequest): BrowserSnapshot {
        val script = buildString {
            appendLine("const page = new Page();")
            appendLine("await page.goto(" + jsString(request.url) + ", { waitUntil: 'domcontentloaded' });")
            request.steps.forEach { step ->
                when (step) {
                    is BrowserStep.WaitFor -> appendLine("page.waitForSelector(${jsString(step.selector)});")
                    is BrowserStep.Fill -> appendLine("page.fill(${jsString(step.selector)}, " + jsString(step.value) + ");")
                    is BrowserStep.Click -> appendLine("page.click(${jsString(step.selector)});")
                    is BrowserStep.JavaScript -> appendLine(
                        "if (await page.evaluate(${jsString(scriptExpression(step.source))}) !== 'ok') " +
                            "throw new Error('JavaScript action did not complete');",
                    )
                    is BrowserStep.Press -> appendLine("page.press(\":focus\", ${jsString(step.key.name)});")
                }
            }
            appendLine("const html = await page.evaluate('document.documentElement.outerHTML');")
            appendLine("const url = await page.evaluate('location.href');")
            appendLine("console.log(JSON.stringify({ html, url }));")
        }
        val page = Json.parseToJsonElement(execute(request, listOf("run", "-"), script)).jsonObject
        return BrowserSnapshot(page.getValue("html").jsonPrimitive.content, page.getValue("url").jsonPrimitive.content)
    }

    private fun execute(request: BrowserRequest, args: List<String>, script: String? = null): String {
        val directory = Files.createTempDirectory("skrape-lightpanda-")
        val stdout = directory.resolve("stdout")
        val stderr = directory.resolve("stderr")
        val stdin = directory.resolve("stdin")
        try {
            val builder = ProcessBuilder(listOf(executable.toAbsolutePath().toString()) + args)
                .redirectOutput(stdout.toFile()).redirectError(stderr.toFile())
            builder.environment()["LIGHTPANDA_DISABLE_TELEMETRY"] = "true"
            if (script != null) {
                Files.writeString(stdin, script)
                builder.redirectInput(stdin.toFile())
            }
            val process = builder.start()
            try {
                process.outputStream.close()
                if (!process.waitFor(request.timeoutMillis.toLong(), TimeUnit.MILLISECONDS)) {
                    throw BrowserTimeout("Lightpanda exceeded its process deadline")
                }
                val output = Files.readString(stdout)
                if (process.exitValue() != 0) {
                    val error = Files.readString(stderr).trim()
                    val reason = runCatching {
                        Json.parseToJsonElement(output).jsonObject["error"]?.jsonPrimitive?.content
                    }.getOrNull()
                    if (reason?.contains("timeout", ignoreCase = true) == true) throw BrowserTimeout(reason)
                    error("Lightpanda exited with code " + process.exitValue() + ": " + (reason ?: error))
                }
                return output
            } finally {
                if (process.isAlive) process.destroyForcibly()
            }
        } finally {
            Files.deleteIfExists(stdout)
            Files.deleteIfExists(stderr)
            Files.deleteIfExists(stdin)
            Files.deleteIfExists(directory)
        }
    }
}
