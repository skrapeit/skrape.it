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
import it.skrape.browser.Key
import it.skrape.browser.NavigationCapabilities
import it.skrape.browser.ProxyCapabilities
import it.skrape.browser.validate
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.io.path.isExecutable
import kotlin.time.TimeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import it.skrape.fetcher.requestTimeoutMillis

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
            runInterruptible(Dispatchers.IO) { renderInProcess(input) }
        } catch (error: TimeoutException) {
            currentCoroutineContext().ensureActive()
            throw BrowserTimeout("CDP command timed out", error)
        } catch (error: IOException) {
            currentCoroutineContext().ensureActive()
            throw BrowserFailure("Could not run browser at $executable", error)
        }
    }

    private fun renderInProcess(request: BrowserRequest): BrowserSnapshot {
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
                    val target = connection.command("Target.createTarget", buildJsonObject {
                        put("url", "about:blank")
                    })
                    val attached = connection.command("Target.attachToTarget", buildJsonObject {
                        put("targetId", checkNotNull(target.text("targetId")))
                        put("flatten", true)
                    })
                    CdpPage(connection, checkNotNull(attached.text("sessionId")), deadline, moli).render(request)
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

private class CdpPage(
    private val connection: CdpConnection,
    private val session: String,
    private val deadline: Deadline,
    private val moli: Boolean,
) {
    fun render(request: BrowserRequest): BrowserSnapshot {
        command("Page.enable")
        val navigation = CdpNavigation(session, checkNotNull(mainFrame().text("id")))
        // Use the same URL normalization as the browser for every intercepted hop.
        val origin = if (request.headers.isEmpty()) null else {
            evaluate("new URL(${JsonPrimitive(request.url)}).origin + '/'").jsonPrimitive.content
        }
        val intercept = CdpInterception(request, session, connection, origin)
        connection.onEvent = { event ->
            navigation.receive(event)
            intercept.receive(event)
        }
        intercept.enable()
        command("Network.enable")
        command("Page.setLifecycleEventsEnabled", buildJsonObject { put("enabled", true) })
        val started = command("Page.navigate", buildJsonObject { put("url", request.url) })
        started.text("errorText")?.let { throw BrowserFailure("CDP navigation failed: $it") }
        awaitDocument(navigation, started.text("loaderId"))

        request.steps.forEach(::perform)
        val loader = mainFrame().text("loaderId")
        awaitDocument(navigation, loader)
        val snapshot = evaluate(SNAPSHOT_SCRIPT).jsonObject
        val url = checkNotNull(snapshot.text("url"))
        return BrowserSnapshot(
            checkNotNull(snapshot.text("html")), url, navigation.snapshot(loader, url),
        )
    }

    private fun awaitDocument(navigation: CdpNavigation, loader: String?) {
        while (loader != null && navigation.awaiting(loader)) {
            connection.dispatchNextEvent()
        }
    }

    private fun mainFrame(): JsonObject = command("Page.getFrameTree").getValue("frameTree")
        .jsonObject.getValue("frame").jsonObject

    private fun perform(step: BrowserStep) {
        when (step) {
            is BrowserStep.Element -> performElementAction(step)
            is BrowserStep.JavaScript -> if (moli) {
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

    private fun performElementAction(step: BrowserStep.Element) {
        val selector = JsonPrimitive(step.selector).toString()
        val target = "document.querySelector($selector)"
        while (evaluate("$target ? 'found' : 'missing'").jsonPrimitive.content != "found") {
            Thread.sleep(minOf(SELECTOR_POLL_MILLIS, deadline.remainingMillis()))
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

    private fun evaluate(expression: String, awaitPromise: Boolean = false): kotlinx.serialization.json.JsonElement {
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

    private fun command(method: String, params: JsonObject? = null): JsonObject =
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
