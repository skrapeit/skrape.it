package it.skrape.browser.cdp

import it.skrape.browser.BrowserAction
import it.skrape.browser.BrowserCondition
import it.skrape.browser.BrowserControl
import it.skrape.browser.BrowserControlExecutor
import it.skrape.browser.BrowserObservation
import it.skrape.browser.BrowserObservationExecutor
import it.skrape.browser.BrowserOperation
import it.skrape.browser.BrowserPlan
import it.skrape.browser.BrowserEvaluation
import it.skrape.browser.BrowserEvaluator
import it.skrape.browser.BrowserExpression
import it.skrape.browser.UnsupportedBrowserOperation
import it.skrape.browser.UnsupportedBrowserOption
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
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import it.skrape.fetcher.requestTimeoutMillis

private enum class Engine(val label: String, val proxy: ProxyCapabilities) {
    CHROMIUM("Chromium", ProxyCapabilities(http = true, authentication = true, socks5 = true)),
    BLOOD("Blood Browser", ProxyCapabilities(http = true, authentication = true)),
}

/** Controls one supplied executable over its private DevTools pipe. No installation or fallback. */
public class CdpBackend private constructor(
    private val executable: Path,
    private val engine: Engine,
) : BrowserControlExecutor, BrowserEvaluator, BrowserObservationExecutor {
    /** Use Chromium Headless Shell on Linux or macOS. */
    public constructor(executable: Path) : this(executable, Engine.CHROMIUM)

    public companion object {
        /**
         * Opt into Blood Browser with a caller-provisioned [executable]. Tested with 0.1.12 on Linux ARM64.
         * Use trusted pages in an isolated environment. Worker processes do not provide a sandbox.
         * The caller verifies the binary. Rendering rejects a missing path and unsupported proxy options.
         */
        public fun blood(executable: Path): CdpBackend = CdpBackend(executable, Engine.BLOOD)
    }

    override fun capabilities(steps: List<BrowserStep>): BrowserCapabilities = BrowserCapabilities(
        backend = "${engine.label} CDP",
        actions = when (engine) {
            Engine.CHROMIUM -> BrowserAction.entries.toSet()
            Engine.BLOOD -> setOf(
                BrowserAction.WAIT_FOR, BrowserAction.CLICK, BrowserAction.FILL, BrowserAction.PRESS,
                BrowserAction.JAVASCRIPT,
            )
        },
        navigation = NavigationCapabilities(BrowserSupport.CONDITIONAL),
        proxy = engine.proxy,
        requestHeaders = true,
    )

    override val supportedConditions: Set<String> get() = buildSet {
        add("condition.text@1")
        add("condition.count@1")
        add("condition.attribute@1")
        if (engine == Engine.CHROMIUM) add("condition.visibility@1")
    }

    override val supportedControls: Set<String> get() = when (engine) {
        Engine.CHROMIUM -> setOf(
            "control.select@1", "control.check@1", "control.uncheck@1", "control.scrollTo@1", "control.hover@1",
        )
        Engine.BLOOD -> emptySet()
    }

    override suspend fun execute(plan: BrowserPlan): BrowserSnapshot {
        plan.validateFor(this)
        return run(plan.actionRequest(), plan.operations)
    }

    internal val isChromium: Boolean get() = engine == Engine.CHROMIUM

    override val supportedObservations: Set<String> get() =
        if (isChromium) setOf("observe.navigation@1", "observe.response@1") else emptySet()

    override val supportedEvaluations: Set<String> get() =
        if (isChromium) setOf("result.json@1", "condition.predicate@1") else emptySet()

    override suspend fun evaluate(plan: BrowserPlan, source: BrowserExpression): BrowserEvaluation {
        source.validateFor(plan, this)
        return CdpEvaluation(plan, source).read(this)
    }

    internal suspend fun renderWith(plan: BrowserPlan, extension: CdpExtension): BrowserSnapshot {
        if (!isChromium && !extension.supportsBlood) {
            throw UnsupportedBrowserOption(engine.label, "extended CDP operations")
        }
        plan.validateFor(this)
        return run(plan.actionRequest(), plan.operations, extension)
    }

    override suspend fun render(request: BrowserRequest): BrowserSnapshot {
        val input = request.snapshot()
        input.validate()
        capabilities(input.steps).validate(input)
        return run(input, input.steps.map { BrowserOperation.Action(it) })
    }

    @Suppress("InjectDispatcher")
    private suspend fun run(
        input: BrowserRequest,
        operations: List<BrowserOperation>,
        extension: CdpExtension? = null,
    ): BrowserSnapshot {
        require(Files.isRegularFile(executable) && executable.isExecutable()) {
            "Expected a runnable ${engine.label} executable at $executable"
        }
        return try {
            runInterruptible(Dispatchers.IO) { renderInProcess(input, operations, extension) }
        } catch (error: TimeoutException) {
            currentCoroutineContext().ensureActive()
            throw BrowserTimeout("${engine.label} CDP command timed out", error)
        } catch (error: IOException) {
            currentCoroutineContext().ensureActive()
            throw BrowserFailure("Could not run ${engine.label} at $executable", error)
        }
    }

    private fun renderInProcess(
        request: BrowserRequest,
        operations: List<BrowserOperation>,
        extension: CdpExtension?,
    ): BrowserSnapshot {
        val deadline = Deadline(requestTimeoutMillis(request.timeout), engine.label)
        val profile = Files.createTempDirectory("skrape-cdp-")
        val sensitive = extension != null || operations.any { it !is BrowserOperation.Action }
        val log = if (!sensitive && request.proxyConfig?.username == null && request.headers.isEmpty()) {
            profile.resolve("browser.log")
        } else null
        try {
            // Map the child's inherited DevTools FDs to the Java process streams.
            val builder = ProcessBuilder(
                "/bin/sh", "-c", """exec "$@" 3<&0 4>&1 </dev/null >&2""", "skrape-cdp",
                executable.toAbsolutePath().toString(),
                "--headless",
                "--user-data-dir=$profile",
                "--remote-debugging-pipe",
                "--disable-dev-shm-usage",
            ).redirectError(log?.let { ProcessBuilder.Redirect.to(it.toFile()) } ?: ProcessBuilder.Redirect.DISCARD)
            request.proxyConfig?.let { proxy ->
                // Chromium would otherwise send requests to local destinations directly.
                builder.command().addAll(listOf("--proxy-server=${proxy.endpoint}", "--proxy-bypass-list=<-loopback>"))
            }
            builder.command().add("about:blank")
            val browser = builder.start()
            try {
                return CdpConnection(browser, deadline, engine.label).use { connection ->
                    val target = connection.command("Target.createTarget", buildJsonObject {
                        put("url", "about:blank")
                    })
                    val attached = connection.command("Target.attachToTarget", buildJsonObject {
                        put("targetId", checkNotNull(target.text("targetId")))
                        put("flatten", true)
                    })
                    val page = CdpPage(connection, checkNotNull(attached.text("sessionId")), deadline)
                    page.render(request, operations, extension)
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

/** A single render owns this extension. Hooks run on the CDP command thread within its deadline. */
internal interface CdpExtension {
    /** A terminal evaluation can serialize the document in the same JavaScript turn as its value. */
    val capturedSnapshot: JsonObject? get() = null

    val supportsBlood: Boolean get() = false
    fun beforeNavigation(page: CdpPage) = Unit

    /** Queue work for later. Sending a synchronous command while dispatching can lose a pending reply. */
    fun intercept(event: JsonObject): Boolean = false
    fun afterActions(page: CdpPage, navigation: CdpNavigation)
    fun afterSnapshot(page: CdpPage, navigation: CdpNavigation, snapshot: BrowserSnapshot) = Unit
}

internal class CdpPage(
    private val connection: CdpConnection,
    private val session: String,
    val deadline: Deadline,
) {
    private val controls = CdpControls(::awaitElement, ::command)
    private var observer: CdpObserver? = null

    fun render(
        request: BrowserRequest,
        operations: List<BrowserOperation>,
        extension: CdpExtension?,
    ): BrowserSnapshot {
        command("Page.enable")
        val navigation = CdpNavigation(session, checkNotNull(mainFrame().text("id")))
        // Use the same URL normalization as the browser for every intercepted hop.
        val origin = if (request.headers.isEmpty()) null else {
            evaluate("new URL(${JsonPrimitive(request.url)}).origin + '/'").jsonPrimitive.content
        }
        val intercept = CdpInterception(request, session, connection, origin)
        connection.onEvent = { event ->
            navigation.receive(event)
            if (event.text("sessionId") == session) {
                observer?.receive(event)
                if (extension?.intercept(event) != true) intercept.receive(event)
            }
        }
        intercept.enable()
        command("Network.enable")
        command("Page.setLifecycleEventsEnabled", buildJsonObject { put("enabled", true) })
        extension?.beforeNavigation(this)
        val started = command("Page.navigate", buildJsonObject { put("url", request.url) })
        started.text("errorText")?.let { throw BrowserFailure("${connection.engineName} navigation failed: $it") }
        awaitDocument(navigation, started.text("loaderId"))

        operations.forEachIndexed { index, operation ->
            when (operation) {
                is BrowserOperation.Action -> perform(operation.step)
                is BrowserCondition -> withinDeadline(index, operation.capability) { label ->
                    awaitCondition(navigation, label, operation)
                }
                is BrowserControl -> withinDeadline(index, operation.capability) { label ->
                    controls.perform(label, operation)
                }
                is BrowserObservation -> withinDeadline(index, operation.capability) { label ->
                    observeClick(operation, label)
                }
                else -> throw UnsupportedBrowserOperation(index)
            }
        }
        if (extension != null) {
            awaitDocument(navigation, mainFrame().text("loaderId"))
            extension.afterActions(this, navigation)
        }
        val loader = mainFrame().text("loaderId")
        awaitDocument(navigation, loader)
        val snapshot = extension?.capturedSnapshot ?: evaluate(SNAPSHOT_SCRIPT).jsonObject
        val url = checkNotNull(snapshot.text("url"))
        val result = BrowserSnapshot(
            checkNotNull(snapshot.text("html")), url, navigation.snapshot(loader, url),
        )
        extension?.afterSnapshot(this, navigation, result)
        if (extension != null) deadline.remainingMillis()
        return result
    }

    private fun observeClick(operation: BrowserObservation, label: String) {
        try {
            controls.click(operation.click) {
                // Drain earlier events through a command reply after the final hit test.
                // Arm before mousePressed. Its handler can finish before the command returns.
                connection.observing = true
                val frame = mainFrame()
                observer = CdpObserver(operation, checkNotNull(frame.text("id")), frame.text("loaderId"))
            }
            val active = checkNotNull(observer)
            while (!active.matched) connection.dispatchNextEvent()
            deadline.remainingMillis()
        } catch (_: BrowserFailure) {
            throw BrowserFailure("CDP could not observe $label")
        } finally {
            observer = null
            connection.observing = false
        }
    }

    fun mainFrame(): JsonObject = command("Page.getFrameTree").getValue("frameTree")
        .jsonObject.getValue("frame").jsonObject

    fun perform(step: BrowserStep) {
        when (step) {
            is BrowserStep.Element -> performElementAction(step)
            is BrowserStep.JavaScript -> evaluate(
                "(function () { (function () {\n${step.source}\n})(); return 'ok'; })()",
            )
            is BrowserStep.Press -> when (step.key) {
                Key.Enter -> dispatchKey("Enter", ENTER_KEY_CODE, "\r")
            }
        }
    }

    private fun performElementAction(step: BrowserStep.Element) {
        when (step) {
            is BrowserStep.WaitFor -> awaitElement(step.selector, "return true;")
            is BrowserStep.Fill -> {
                awaitElement(step.selector, "element.focus(); element.select(); return true;")
                if (step.value.isEmpty()) {
                    dispatchKey("Backspace", BACKSPACE_KEY_CODE)
                } else {
                    command("Input.insertText", buildJsonObject { put("text", step.value) })
                }
            }
            is BrowserStep.Click -> controls.click(step.selector)
        }
    }

    private fun awaitElement(selector: String, action: String): JsonElement {
        // Search breadth first. A light DOM match avoids walking the rest of the tree.
        val expression = """
            (() => {
                function firstMatch() {
                    const roots = [document];
                    for (const root of roots) {
                        const match = root.querySelector(${JsonPrimitive(selector)});
                        if (match) return match;
                        for (const node of root.querySelectorAll('*')) {
                            if (node.shadowRoot) roots.push(node.shadowRoot);
                        }
                    }
                    return null;
                }
                const element = firstMatch();
                if (!element) return null;
                $action
            })()
        """.trimIndent()
        while (true) {
            val result = evaluate(expression, awaitPromise = true)
            if (result != JsonNull) return result
            Thread.sleep(minOf(SELECTOR_POLL_MILLIS, deadline.remainingMillis()))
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

    fun evaluate(expression: String, awaitPromise: Boolean = false): JsonElement {
        val data = command("Runtime.evaluate", buildJsonObject {
            put("expression", expression)
            put("returnByValue", true)
            if (awaitPromise) put("awaitPromise", true)
        })
        data["exceptionDetails"]?.jsonObject?.let { details ->
            val reason = data.getValue("result").jsonObject.text("description")
                ?: details["exception"]?.jsonObject?.text("description")
            throw BrowserFailure("JavaScript failed in ${connection.engineName}" + reason?.let { ": $it" }.orEmpty())
        }
        return data.getValue("result").jsonObject.getValue("value")
    }

    fun dispatchNextEvent(): Unit = connection.dispatchNextEvent()

    fun browserCommand(method: String, params: JsonObject? = null): JsonObject = connection.command(method, params)

    fun command(method: String, params: JsonObject? = null): JsonObject =
        connection.command(method, params, session)
}

private fun CdpPage.awaitDocument(navigation: CdpNavigation, loader: String?) {
    while (loader != null && navigation.awaiting(loader)) dispatchNextEvent()
}

internal class Deadline(
    private val timeoutMillis: Int,
    private val engineName: String,
    private val start: TimeMark = TimeSource.Monotonic.markNow(),
) {
    fun remainingMillis(): Long {
        val remaining = timeoutMillis - start.elapsedNow().inWholeMilliseconds
        if (remaining <= 0) throw BrowserTimeout("$engineName CDP render exceeded $timeoutMillis ms")
        return remaining
    }
}

private inline fun withinDeadline(index: Int, capability: String, run: (String) -> Unit) {
    val label = "step ${index + 1} ($capability)"
    try {
        run(label)
    } catch (_: BrowserTimeout) {
        throw BrowserTimeout("CDP timed out at $label")
    } catch (_: TimeoutException) {
        throw BrowserTimeout("CDP timed out at $label")
    }
}

internal const val SNAPSHOT_SCRIPT = """
    (() => {
        const doctype = document.doctype ? new XMLSerializer().serializeToString(document.doctype) : '';
        return { url: location.href, html: doctype + document.documentElement.outerHTML };
    })()
""".trimIndent()

internal const val SELECTOR_POLL_MILLIS = 40L
private const val ENTER_KEY_CODE = 13
private const val BACKSPACE_KEY_CODE = 8
