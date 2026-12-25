package it.skrape.script.host

import it.skrape.browser.protocol.*
import it.skrape.internal.dom.escapeCssIdentifier
import it.skrape.internal.parser.nodes.*
import it.skrape.script.port.HostBridge
import it.skrape.script.port.JavaScriptEngine
import it.skrape.script.port.JavaScriptRealm
import it.skrape.script.port.Resource
import it.skrape.script.port.Script
import kotlin.io.encoding.Base64
import kotlin.uuid.Uuid

// TextEncoder and base64 use one code unit per byte.
private fun ByteArray.binaryString() = CharArray(size) { this[it].toUByte().toInt().toChar() }.concatToString()

private fun String.binaryBytes() = ByteArray(length) { this[it].code.toByte() }

/** A missing entry is unavailable. The host never falls back to live network access. */
internal fun interface ResourceLoader {
    val policy: String? get() = null
    fun get(absoluteUrl: String, request: ResourceRequest): Resource?
}

internal class QuotaExceeded(reason: String) : IllegalStateException(reason)

/** Cumulative, per-document limits. Input and output strings are charged in UTF-16 code units. */
internal class PageBudget(
    private var calls: Int = 200_000,
    private var characters: Int = 32 * 1024 * 1024,
    private var requests: Int = 128,
    private var scripts: Int = 256,
) {
    private var exhausted: String? = null

    fun check() {
        exhausted?.let { throw QuotaExceeded(it) }
    }

    private fun reject(reason: String): Nothing {
        exhausted = reason
        throw QuotaExceeded(reason)
    }

    fun charge(length: Int) {
        check()
        if (length > characters) reject("document character budget")
        characters -= length
    }

    fun call() {
        check()
        if (--calls < 0) reject("bridge call budget")
    }

    fun request() {
        check()
        if (--requests < 0) reject("resource budget")
    }

    fun script() {
        check()
        if (--scripts < 0) reject("script budget")
    }
}

/** A single document owns the realm, the DOM handles, queued scripts and the resource policy. */
internal class PageHost(
    private val url: String,
    private val engine: JavaScriptEngine,
    private val resources: ResourceLoader,
    private val strict: Boolean = false,
    private val budget: PageBudget = PageBudget(),
    private val exchange: ((String, String) -> String)? = null,
    animationRead: String? = null,
) : HostBridge, AutoCloseable {
    private class Pending(val element: Element, val script: Script?, val cachedModule: String? = null)
    private enum class Phase { PARSING, FINISHING, FINISHED, CLOSED }

    private val readFrame = animationRead?.let {
        Script(PreviewWire.read(it), "frame-read.js")
    }
    private val afterAction = if (readFrame == null) sessionTimers else Script("drainTasks(0)", "timers.js")
    private val rules = PagePolicy(resources.policy, exchange)
    private val dom = DomBridge(rules, budget)
    fun allowBase(address: String) = rules.allowBase(address)
    fun meta(element: Element) {
        if (!element.attr("http-equiv").equals("Content-Security-Policy", true)) return
        dom.beforePolicyChange(element)
        if (rules.meta(element)) realm?.applyPolicy()
    }
    private val modules = PageModules(url)
    private val dynamic = ArrayDeque<Pending>()
    private val late = mutableListOf<Pending>()
    private val writes = StringBuilder()
    private var phase = Phase.PARSING
    private var snapshotUrl = url
    var consumed = 0
        private set
    var destination: String? = null
        private set
    private var current: Element? = null
    private var realm: JavaScriptRealm? = null
    private val failures = mutableListOf<String>()
    val errors: List<String> get() = failures
    private fun record(error: String) {
        if (failures.size < 64) failures.add(error.take(1024))
    }

    private fun response(address: String, request: ResourceRequest): Resource.Text? =
        resource(address, request) as? Resource.Text

    private fun resource(address: String, request: ResourceRequest): Resource? {
        if (address.any { it <= ' ' } || !WorkerWire.fitsUrl(address)) return null
        budget.request()
        return resources.get(address, request)
    }

    fun execute(document: Document, element: Element): String {
        check(phase == Phase.PARSING)
        budget.check()
        if (destination != null) return ""
        val type = element.attr("type").substringBefore(';').trim().lowercase()
        val module = type == "module"
        if (type == "importmap" && !element.hasAttr("src")) {
            if (!rules.inline(element, element.data())) return ""
            prepare(document)
            budget.script()
            runScript(Pending(element, registerImports))
            return ""
        }
        if (!module && (type !in classicTypes || element.hasAttr("nomodule"))) return ""
        val external = element.hasAttr("src")
        val source = if (external) {
            val name = try {
                resolveUrl(document.baseUri, element.attr("src"))
            } catch (_: IllegalArgumentException) {
                return ""
            }
            if (module && modules.registered(name)) return ""
            externalScript(element, name, module, dynamic = false) ?: return ""
        } else {
            if (!rules.inline(element, element.data())) return ""
            if (module) modules.inline(element.data(), document.baseUri, element.credentials())
            else Script(element.data(), "inline.js")
        }
        if (source.source.isBlank()) return ""
        budget.script()
        budget.charge(source.source.length)
        prepare(document)
        val pending = Pending(element, source)
        if (module || (external && (element.hasAttr("defer") || element.hasAttr("async")))) {
            late.add(pending)
            return ""
        }
        runScript(pending)
        // The parser resumes outside the bridge and may insert or reparent elements.
        dom.invalidateTree()
        return writes.toString()
    }

    private fun JavaScriptRealm.applyPolicy() {
        if (rules.restrictEval) evaluate(restrictEval)
        if (rules.restrictWasm) evaluate(restrictWasm)
    }

    private fun prepare(document: Document) {
        dom.attach(document)
        if (realm == null) {
            val instance = engine.open(this)
            realm = instance
            instance.bootstrap()
            instance.applyPolicy()
            if (readFrame != null) instance.evaluate(Script("useFrameClock()", "frame-clock.js"))
            budget.check()
        }
    }

    private fun evaluate(script: Script): Boolean {
        try {
            checkNotNull(realm).evaluate(script)
        } catch (failure: Exception) {
            if (strict) throw failure
            record(failure.toString().substringBefore('\n'))
            return false
        } finally {
            // Callback failures may have been caught by JavaScript.
            budget.check()
        }
        return true
    }

    private fun runScript(job: Pending): Boolean {
        val script = job.script ?: return job.cachedModule?.let(modules::succeeded) == true
        current = job.element.takeUnless { script.module }
        writes.clear()
        try {
            return if (script.module) modules.evaluate(script, ::evaluate) else evaluate(script)
        } finally {
            current = null
        }
    }

    // A native evaluation must finish before the next one starts. A load listener can enqueue
    // further scripts, so drain iteratively under the same per-document budget.
    private fun drainScripts() {
        while (destination == null && dynamic.isNotEmpty()) {
            val job = dynamic.removeFirst()
            val event = if (runScript(job)) "load" else "error"
            evaluate(Script("scriptEvent(${dom.scriptId(job.element)},'$event')", "script-event.js"))
        }
    }

    private fun externalScript(element: Element, address: String, module: Boolean, dynamic: Boolean): Script? {
        val kind = if (module) Destination.MODULE else Destination.SCRIPT
        val request = element.resourceRequest(kind).copy(dynamic = dynamic)
        val text = response(address, request) ?: return null
        if (module) modules.registerEntry(address, request.credentials, text)
        return Script(text.body, address, module)
    }

    private fun queueScript(node: Int, kind: String, value: String): String {
        budget.script()
        val element = dom.script(node)
        val cached = value.takeIf { kind == "moduleSrc" && modules.registered(it) }
        val source = when (kind) {
            "module" -> if (rules.inline(element, value)) {
                modules.inline(value, element.baseUri.ifEmpty { url }, element.credentials())
            } else null
            "src", "moduleSrc" -> if (cached != null || value.isEmpty()) null else {
                externalScript(element, value, module = kind == "moduleSrc", dynamic = true)
                    ?.also { budget.charge(it.source.length) }
            }
            else -> error("Invalid script type")
        }
        dynamic.addLast(Pending(element, source, cached))
        return ""
    }

    private fun beginCall(argument: String, value: String) {
        check(phase == Phase.PARSING || phase == Phase.FINISHING)
        budget.call()
        budget.charge(argument.length)
        budget.charge(value.length)
    }

    override fun fetch(url: String, options: String): Resource? {
        beginCall(url, options)
        val mode = RequestMode.valueOf(options.substringBefore(':'))
        val credentials = Credentials.valueOf(options.substringAfter(':').substringBefore('\n'))
        val fetch = FetchOptions.decode(options.substringAfter('\n'))
        val result = resource(url, ResourceRequest(Destination.FETCH, mode, credentials, fetch = fetch)) ?: return null
        when (result) {
            is Resource.Text -> budget.charge(result.body.length + 1)
            is Resource.Binary -> budget.charge(result.frame.size)
        }
        return result
    }

    override fun call(operation: String, node: Int, argument: String, value: String): String {
        beginCall(argument, value)
        val result = when (operation) {
            "url" -> url
            "viewport" -> "${Viewport.WIDTH},${Viewport.HEIGHT}"
            "cssEscape" -> escapeCssIdentifier(argument)
            "cssCondition" -> if (supportsCss(argument)) "1" else "0"
            "cssSupports" -> if (supportsCss(argument, value)) "1" else "0"
            "matchMedia" -> if (Viewport.matches(argument)) "1" else "0"
            "encode" -> argument.encodeToByteArray().binaryString()
            "decode" -> argument.binaryBytes().decodeToString()
            "atob" -> Base64.decode(argument).binaryString()
            "btoa" -> Base64.encode(argument.binaryBytes())
            "randomUUID", "blobId" -> Uuid.random().toString()
            "cookies", "setCookie" -> checkNotNull(exchange)(operation, argument)
            "navigate" -> {
                check(exchange != null)
                val target = resolveUrl(url, argument)
                if (value != "form" || rules.allowForm(target)) destination = target
                ""
            }
            "previewResult" -> {
                require(argument.length <= PreviewWire.RESULT_BYTES)
                previewResult = argument
                ""
            }
            "snapshotURL" -> {
                snapshotUrl = argument
                ""
            }
            "urlParts" -> urlParts(value.ifEmpty { url }, argument).orEmpty()
            "resolve" -> resolveUrl(value.ifEmpty { url }, argument)
            "current" -> dom.ref(current)
            "moduleScope" -> {
                modules.selectScope(value, argument)
                ""
            }
            "moduleMap" -> {
                modules.registerImport(argument, value)
                ""
            }
            "moduleURL" -> modules.resolve(argument, value)
            "moduleCompiled" -> modules.compiled(argument)
            "queueScript" -> queueScript(node, argument, value)
            "inlineScript" -> {
                budget.script()
                if (rules.inline(dom.script(node), argument)) "1" else ""
            }
            "moduleSource" -> {
                modules.loadDependency(argument) { address, request ->
                    budget.script()
                    response(address, request)?.also { budget.charge(it.body.length) }
                }
            }
            "stylesheet" -> {
                val loaded = dom.stylesheet(node) { element ->
                    loadStyle(argument, element.resourceRequest(Destination.STYLE))
                }
                if (loaded) "1" else ""
            }
            "blocked" -> ""
            "error" -> {
                record(argument)
                ""
            }
            "write" -> {
                check(phase == Phase.PARSING && current != null) { "No parser insertion point" }
                require(argument.length <= 1_048_576 - writes.length) { "write limit" }
                writes.append(argument)
                ""
            }
            else -> dom.apply(operation, node, argument, value, url)
        }
        // Pending module sources were already charged when the parser queued them.
        if (operation != "moduleSource") budget.charge(result.length)
        return result
    }

    var previewResult: String = ""
        private set

    private fun loadStyle(address: String, request: ResourceRequest): String? =
        response(address, request)?.body?.also { budget.charge(it.length) }

    fun stylesheet(link: Element) = dom.loadStylesheet(link, ::loadStyle)

    fun loadStylesheets(document: Document) {
        for (element in document.stream()) {
            if (element.normalName() == "link") stylesheet(element)
        }
    }

    fun layout(document: Document, preview: Preview?): String = dom.layout(document, preview)

    fun finish() = finish {}

    fun snapshot(
        document: Document,
        steps: List<String>,
        next: ((String) -> List<String>)? = null,
    ): String {
        if (steps.isNotEmpty() || next != null) prepare(document)
        finish { runtime ->
            var actions = steps
            while (true) {
                consumed = 0
                previewResult = ""
                for (step in actions) {
                    if (destination != null) break
                    action(runtime, step)
                }
                if (destination != null) break
                runtime.evaluate(captureUrl)
                budget.check()
                actions = next?.invoke(snapshotUrl) ?: break
            }
        }
        return snapshotUrl
    }

    // A tick accepts only a duration. The read expression is fixed before the page loads.
    fun animationFrame(elapsed: Int): String {
        val read = checkNotNull(readFrame)
        val runtime = checkNotNull(realm)
        previewResult = ""
        runtime.evaluate(Script("advanceFrame($elapsed)", "frame.js"))
        drainScripts()
        budget.check()
        check(destination == null) { "Navigation during animation" }
        runtime.evaluate(read)
        val result = previewResult
        // Reads and their microtasks can enqueue scripts, timers or another frame.
        drainScripts()
        budget.check()
        if (destination == null) runtime.evaluate(frameStatus)
        budget.check()
        check(destination == null) { "Navigation during frame read" }
        return previewResult + result
    }

    private fun action(runtime: JavaScriptRealm, step: String) {
        budget.script()
        budget.charge(step.length)
        runtime.evaluate(Script(step, "action.js"))
        budget.check()
        consumed++
        drainScripts()
        if (destination == null) {
            evaluate(afterAction)
            drainScripts()
        }
    }

    private inline fun finish(actions: (JavaScriptRealm) -> Unit) {
        check(phase == Phase.PARSING)
        phase = Phase.FINISHING
        try {
            val runtime = realm ?: return
            if (destination == null && late.any { it.script?.module == true }) evaluate(interactive)
            for (script in late) {
                if (destination != null) return
                runScript(script)
            }
            drainScripts()
            if (destination == null) evaluate(events)
            drainScripts()
            if (destination == null) evaluate(if (exchange == null) timers else afterAction)
            drainScripts()
            if (destination == null) actions(runtime)
        } finally {
            phase = Phase.FINISHED
            late.clear()
        }
    }

    override fun close() {
        if (phase == Phase.CLOSED) return
        phase = Phase.CLOSED
        val owned = realm
        realm = null
        late.clear()
        dynamic.clear()
        dom.clear()
        owned?.close()
    }

    private companion object {
        val classicTypes = setOf("", "text/javascript", "application/javascript", "text/ecmascript", "application/ecmascript")
        val restrictWasm = Script("restrictWasmCompilation()", "policy.js")
        val restrictEval = Script("restrictCodeGeneration()", "policy.js")
        val registerImports = Script("registerImports()", "importmap.js")
        val interactive = Script("document.readyState='interactive'", "interactive.js")
        val captureUrl = Script("bridge('snapshotURL',0,String(location.href),'')", "snapshot.js")
        val events = Script("endOfPage()", "events.js")
        val frameStatus = Script("bridge('previewResult',0,hasFrameWork()?'1':'0','')", "frame-status.js")
        val sessionTimers = Script("drainTasks(250)", "timers.js")
        val timers = Script("drainTasks(50)", "timers.js")
    }
}
