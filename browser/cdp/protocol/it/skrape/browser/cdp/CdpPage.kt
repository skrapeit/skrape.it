package it.skrape.browser.cdp

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.BrowserStep
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.Key
import kotlin.time.TimeSource
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

internal enum class Engine { CHROMIUM, MOLI, EMBEDDED_MOLI }

internal suspend fun CdpSession.renderPage(
    request: BrowserRequest,
    deadline: Deadline,
    engine: Engine,
): BrowserSnapshot {
    val target = command("Target.createTarget", buildJsonObject {
        put("url", "about:blank")
    })
    val attached = command("Target.attachToTarget", buildJsonObject {
        put("targetId", checkNotNull(target.text("targetId")))
        put("flatten", true)
    })
    return CdpPage(this, checkNotNull(attached.text("sessionId")), deadline, engine).render(request)
}

private class CdpPage(
    private val connection: CdpSession,
    private val session: String,
    private val deadline: Deadline,
    private val engine: Engine,
) {
    suspend fun render(request: BrowserRequest): BrowserSnapshot {
        command("Page.enable")
        val navigation = CdpNavigation(session, checkNotNull(mainFrame().text("id")))
        // Use the same URL normalization as the browser for every intercepted hop.
        val origin = if (request.headers.isEmpty()) null else {
            evaluate("new URL(${JsonPrimitive(request.url)}).origin + '/'").jsonPrimitive.content
        }
        connection.onEvent = { navigation.receive(it) }
        connection.intercept(request, session, origin)
        command("Network.enable")
        command("Page.setLifecycleEventsEnabled", buildJsonObject { put("enabled", true) })
        val started = command("Page.navigate", buildJsonObject { put("url", request.url) })
        started.text("errorText")?.let { throw BrowserFailure("CDP navigation failed: $it") }
        awaitDocument(navigation, started.text("loaderId"))

        for (step in request.steps) perform(step)
        val loader = mainFrame().text("loaderId")
        awaitDocument(navigation, loader)
        val snapshot = evaluate(SNAPSHOT_SCRIPT).jsonObject
        val url = checkNotNull(snapshot.text("url"))
        return BrowserSnapshot(
            checkNotNull(snapshot.text("html")), url, navigation.snapshot(loader, url),
        )
    }

    private suspend fun awaitDocument(navigation: CdpNavigation, loader: String?) {
        while (loader != null && navigation.awaiting(loader)) {
            connection.dispatchNextEvent()
        }
    }

    private suspend fun mainFrame(): JsonObject = command("Page.getFrameTree").getValue("frameTree")
        .jsonObject.getValue("frame").jsonObject

    private suspend fun perform(step: BrowserStep) {
        when (step) {
            is BrowserStep.Element -> performElementAction(step)
            is BrowserStep.JavaScript -> if (engine != Engine.CHROMIUM) {
                // Match Moli fetch --eval-file even when a later action requires CDP.
                evaluate("(async () => {\n${step.source}\n})().then(() => 'ok')", awaitPromise = true)
            } else {
                evaluate("(function () { (function () {\n${step.source}\n})(); return 'ok'; })()")
            }
            is BrowserStep.Press -> when (step.key) {
                Key.Enter -> dispatchKey("Enter", ENTER_KEY_CODE, "\r")
            }
        }
    }

    private suspend fun performElementAction(step: BrowserStep.Element) {
        val selector = JsonPrimitive(step.selector).toString()
        val target = "document.querySelector($selector)"
        while (evaluate("$target ? 'found' : 'missing'").jsonPrimitive.content != "found") {
            delay(minOf(SELECTOR_POLL_MILLIS, deadline.remainingMillis()))
        }
        when (step) {
            is BrowserStep.WaitFor -> Unit
            is BrowserStep.Fill -> {
                evaluate("(() => { const input = $target; input.focus(); input.select(); return true; })()")
                if (step.value.isEmpty()) {
                    dispatchKey("Backspace", BACKSPACE_KEY_CODE)
                } else {
                    command("Input.insertText", buildJsonObject { put("text", step.value) })
                }
            }
            is BrowserStep.Click -> if (engine == Engine.EMBEDDED_MOLI) {
                // The embedded API lacks coordinate hit testing. DOM activation is untrusted.
                evaluate("(() => { $target.click(); return true; })()")
            } else {
                clickAtCenter(target)
            }
        }
    }

    private suspend fun clickAtCenter(target: String) {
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

    private suspend fun dispatchKey(key: String, virtualKeyCode: Int, text: String? = null) {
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

    private suspend fun evaluate(expression: String, awaitPromise: Boolean = false): JsonElement {
        val data = command("Runtime.evaluate", buildJsonObject {
            put("expression", expression)
            put("returnByValue", true)
            if (awaitPromise) put("awaitPromise", true)
        })
        if ("exceptionDetails" in data) {
            val reason = data.getValue("result").jsonObject.text("description")
            throw BrowserFailure(reason ?: "JavaScript failed in CDP")
        }
        return data.getValue("result").jsonObject.getValue("value")
    }

    private suspend fun command(method: String, params: JsonObject? = null): JsonObject =
        connection.command(method, params, session)
}

internal class Deadline(private val timeoutMillis: Int) {
    private val start = TimeSource.Monotonic.markNow()

    fun remainingMillis(): Long {
        val remaining = timeoutMillis - start.elapsedNow().inWholeMilliseconds
        if (remaining <= 0) throw BrowserTimeout("CDP render exceeded $timeoutMillis ms")
        return remaining
    }
}

private const val SNAPSHOT_SCRIPT = """
    (() => {
        const doctype = document.doctype ? new XMLSerializer().serializeToString(document.doctype) : '';
        return { url: location.href, html: doctype + document.documentElement.outerHTML };
    })()
""".trimIndent()

private const val SELECTOR_POLL_MILLIS = 40L
private const val ENTER_KEY_CODE = 13
private const val BACKSPACE_KEY_CODE = 8
