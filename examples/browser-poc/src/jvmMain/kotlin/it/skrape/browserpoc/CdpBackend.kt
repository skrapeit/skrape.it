package it.skrape.browserpoc

import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.BrowserStep
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.Key
import it.skrape.browser.Navigation
import it.skrape.browser.skrape
import it.skrape.browser.validate
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.io.path.isExecutable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

class CdpBackend(private val executable: Path) : BrowserBackend {
    override suspend fun render(request: BrowserRequest): BrowserSnapshot = runInterruptible(Dispatchers.IO) {
        request.validate()
        require(executable.isExecutable()) { "Set SKRAPE_CHROMIUM to a Chromium executable" }
        val deadline = Deadline(request.timeoutMillis)
        val profile = Files.createTempDirectory("skrape-cdp-")
        val log = profile.resolve("chromium.log")
        try {
            val browser = ProcessBuilder(
                executable.toAbsolutePath().toString(),
                "--headless",
                "--user-data-dir=$profile",
                "--remote-debugging-address=127.0.0.1",
                "--remote-debugging-port=0",
                "about:blank",
            ).redirectErrorStream(true).redirectOutput(log.toFile()).start()
            try {
                CdpConnection(debugEndpoint(browser, profile, log, deadline), deadline).use { connection ->
                    val target = connection.command("Target.createTarget", buildJsonObject { put("url", "about:blank") })
                    val attached = connection.command("Target.attachToTarget", buildJsonObject {
                        put("targetId", checkNotNull(target.text("targetId")))
                        put("flatten", true)
                    })
                    CdpPage(connection, checkNotNull(attached.text("sessionId")), deadline).render(request)
                }
            } finally {
                browser.destroy()
                if (!browser.waitFor(750, TimeUnit.MILLISECONDS)) browser.destroyForcibly()
            }
        } catch (error: TimeoutException) {
            throw BrowserTimeout("Chromium CDP command timed out", error)
        } finally {
            Files.walk(profile).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists) }
        }
    }

    private fun debugEndpoint(browser: Process, profile: Path, log: Path, deadline: Deadline): URI {
        val portFile = profile.resolve("DevToolsActivePort")
        while (true) {
            check(browser.isAlive) {
                "Chromium exited during startup: " + Files.readString(log).lineSequence().take(3).joinToString(" ")
            }
            if (Files.exists(portFile)) {
                val lines = Files.readAllLines(portFile)
                if (lines.size >= 2 && lines[1].startsWith("/devtools/browser/")) {
                    return URI("ws://127.0.0.1:" + lines[0].toInt() + lines[1])
                }
            }
            Thread.sleep(minOf(25, deadline.remainingMillis()).toLong())
        }
    }
}

private class CdpPage(
    private val connection: CdpConnection,
    private val session: String,
    private val deadline: Deadline,
) {
    fun render(request: BrowserRequest): BrowserSnapshot {
        command("Network.enable")
        command("Page.enable")
        command("Page.setLifecycleEventsEnabled", buildJsonObject { put("enabled", true) })
        val started = command("Page.navigate", buildJsonObject { put("url", request.url) })
        check("errorText" !in started) { "Chromium navigation failed: " + started.text("errorText") }
        val (response, rawHeaders) = awaitNavigation(
            checkNotNull(started.text("frameId")),
            checkNotNull(started.text("loaderId")),
        )

        request.steps.forEach(::perform)
        val html = evaluate("document.documentElement.outerHTML").jsonPrimitive.content
        val url = evaluate("location.href").jsonPrimitive.content
        val headers = rawHeaders.entries.flatMap { (name, value) ->
            value.jsonPrimitive.content.split('\n').map { name to it }
        }
        return BrowserSnapshot(
            html, url,
            Navigation(response.getValue("status").jsonPrimitive.int, response.text("statusText").orEmpty(), headers),
        )
    }

    private fun awaitNavigation(frame: String, loader: String): Pair<JsonObject, JsonObject> {
        val headersByRequestAndStatus = mutableMapOf<Pair<String?, Int>, JsonObject>()
        var responseEvent: JsonObject? = null
        var ready = false
        while (true) {
            val received = responseEvent
            if (ready && received != null) {
                val response = received.getValue("response").jsonObject
                if (received["hasExtraInfo"]?.jsonPrimitive?.booleanOrNull != true) {
                    return response to response.getValue("headers").jsonObject
                }
                val status = response.getValue("status").jsonPrimitive.int
                val raw = headersByRequestAndStatus[received.text("requestId") to status]
                if (raw != null) return response to raw
            }
            val event = connection.nextEvent()
            if (event.text("sessionId") != session) continue
            val data = event.getValue("params").jsonObject
            if (event.text("method") == "Network.responseReceivedExtraInfo") {
                val status = data.getValue("statusCode").jsonPrimitive.int
                headersByRequestAndStatus[data.text("requestId") to status] = data.getValue("headers").jsonObject
                continue
            }
            if (data.text("frameId") != frame || data.text("loaderId") != loader) continue
            when (event.text("method")) {
                "Network.responseReceived" -> responseEvent = data
                "Page.lifecycleEvent" -> if (data.text("name") == "DOMContentLoaded") ready = true
            }
        }
    }

    private fun perform(step: BrowserStep) {
        when (step) {
            is BrowserStep.Element -> performElementAction(step)
            is BrowserStep.JavaScript -> evaluate(scriptExpression(step.source))
            is BrowserStep.Press -> when (step.key) {
                Key.Enter -> dispatchKey("Enter", 13, "\r")
            }
        }
    }

    private fun performElementAction(step: BrowserStep.Element) {
        val selector = jsString(step.selector)
        val target = "document.querySelector($selector)"
        while (evaluate("$target ? 'found' : 'missing'").jsonPrimitive.content != "found") {
            Thread.sleep(minOf(40, deadline.remainingMillis()).toLong())
        }
        when (step) {
            is BrowserStep.WaitFor -> Unit
            is BrowserStep.Fill -> {
                evaluate("(() => { const input = $target; input.focus(); input.select(); return true; })()")
                if (step.value.isEmpty()) {
                    dispatchKey("Backspace", 8)
                } else {
                    command("Input.insertText", buildJsonObject { put("text", step.value) })
                }
            }
            is BrowserStep.Click -> {
                val point = evaluate(
                    """
                    (() => {
                        const element = $target;
                        element.scrollIntoView({ block: 'center', inline: 'center' });
                        const rect = element.getBoundingClientRect();
                        const x = rect.x + rect.width / 2;
                        const y = rect.y + rect.height / 2;
                        if (!element.contains(document.elementFromPoint(x, y))) {
                            throw new Error('Element center is outside its clickable area');
                        }
                        return { x, y };
                    })()
                    """.trimIndent(),
                ).jsonObject
                for (type in listOf("mousePressed", "mouseReleased")) {
                    command("Input.dispatchMouseEvent", buildJsonObject {
                        put("type", type)
                        put("x", point.getValue("x").jsonPrimitive.double)
                        put("y", point.getValue("y").jsonPrimitive.double)
                        put("button", "left")
                        put("clickCount", 1)
                    })
                }
            }
        }
    }

    private fun dispatchKey(key: String, virtualKeyCode: Int, text: String? = null) {
        for (type in listOf("keyDown", "keyUp")) {
            command("Input.dispatchKeyEvent", buildJsonObject {
                put("type", type)
                put("key", key)
                put("code", key)
                put("windowsVirtualKeyCode", virtualKeyCode)
                if (type == "keyDown" && text != null) put("text", text)
            })
        }
    }

    private fun evaluate(expression: String): kotlinx.serialization.json.JsonElement {
        val data = command("Runtime.evaluate", buildJsonObject {
            put("expression", expression)
            put("returnByValue", true)
        })
        check("exceptionDetails" !in data) {
            data.getValue("result").jsonObject.text("description") ?: "JavaScript failed in Chromium"
        }
        return data.getValue("result").jsonObject.getValue("value")
    }

    private fun command(method: String, params: JsonObject? = null): JsonObject =
        connection.command(method, params, session)
}
