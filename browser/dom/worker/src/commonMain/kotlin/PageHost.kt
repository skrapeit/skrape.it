package it.skrape.script.host

import it.skrape.browser.protocol.*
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
    private class Pending(val element: Element, val script: Script?) {
        val credentials = if (script?.module == true) element.resourceRequest(Destination.MODULE).credentials else null
    }
    private enum class Phase { PARSING, FINISHING, FINISHED, CLOSED }

    private val readFrame = animationRead?.let {
        Script(PreviewWire.read(it), "frame-read.js")
    }
    private val afterAction = if (readFrame == null) sessionTimers else Script("drainTasks(0)", "timers.js")
    private val rules = PagePolicy(resources.policy, exchange)
    private val dom = DomBridge(rules)
    fun allowBase(address: String) = rules.allowBase(address)
    fun meta(element: Element) {
        if (!element.attr("http-equiv").equals("Content-Security-Policy", true)) return
        dom.beforePolicyChange(element)
        if (rules.meta(element)) realm?.applyPolicy()
    }
    private val entries = mutableSetOf<String>()
    private val moduleCredentials = mutableMapOf<String, Credentials>()
    private val imports = mutableMapOf<String, String>()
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

    private fun response(address: String, request: ResourceRequest): String? =
        (resource(address, request) as? Resource.Text)?.body

    private fun resource(address: String, request: ResourceRequest): Resource? {
        if (address.any { it <= ' ' } || address.length > WorkerWire.URL_BYTES) return null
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
            if (module && !entries.add(name)) return ""
            val kind = if (module) Destination.MODULE else Destination.SCRIPT
            Script(response(name, element.resourceRequest(kind)) ?: return "", name, module)
        } else {
            if (!rules.inline(element, element.data())) return ""
            Script(element.data(), if (module) document.baseUri else "inline.js", module)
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
        val script = job.script ?: return false
        job.credentials?.let { moduleCredentials[script.name] = it }
        current = job.element.takeUnless { script.module }
        writes.clear()
        try {
            return evaluate(script)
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
            evaluate(Script("scriptEvent(${dom.ref(job.element)},'$event')", "script-event.js"))
        }
    }

    private fun queueScript(node: Int, kind: String, value: String): String {
        budget.script()
        val element = dom.script(node)
        val source = when (kind) {
            "module" -> if (rules.inline(element, value)) {
                Script(value, element.baseUri.ifEmpty { url }, module = true)
            } else null
            "src", "moduleSrc" -> value.takeIf(String::isNotEmpty)?.let { address ->
                val module = kind == "moduleSrc"
                val destination = if (module) Destination.MODULE else Destination.SCRIPT
                val request = element.resourceRequest(destination).copy(dynamic = true)
                response(address, request)?.let { text ->
                    budget.charge(text.length)
                    Script(text, address, module)
                }
            }
            else -> error("Invalid script type")
        }
        dynamic.addLast(Pending(element, source))
        return ""
    }

    private fun moduleUrl(specifier: String, referrer: String): String {
        require(specifier.length <= 8192)
        val base = referrer.takeIf { it.isHttpUrl() } ?: url
        val path = when {
            specifier.isHttpUrl() || specifier.startsWith("/") || specifier.startsWith("./") ||
                specifier.startsWith("../") -> resolveUrl(base, specifier)
            else -> {
                val key = imports.keys.asSequence().filter { it == specifier || it.endsWith('/') && specifier.startsWith(it) }
                    .maxByOrNull(String::length) ?: error("Unknown module")
                val target = imports.getValue(key)
                if (specifier == key) target else resolveUrl(target, specifier.removePrefix(key)).also {
                    require(it.startsWith(target)) { "Module escaped prefix" }
                }
            }
        }
        require(path.isHttpUrl() && path.length <= 8192 && path.none { it <= ' ' })
        // QuickJS also normalizes cache hits. A later importer must not change
        // the credentials that the first load established for this module.
        if (path !in moduleCredentials) {
            moduleCredentials[path] = moduleCredentials[referrer] ?: Credentials.SAME_ORIGIN
        }
        return path
    }

    private fun String.isHttpUrl(): Boolean = startsWith("https://") || startsWith("http://")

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
            "encode" -> argument.encodeToByteArray().binaryString()
            "decode" -> argument.binaryBytes().decodeToString()
            "atob" -> Base64.decode(argument).binaryString()
            "btoa" -> Base64.encode(argument.binaryBytes())
            "randomUUID" -> Uuid.random().toString()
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
            "resolve" -> resolveUrl(value.ifEmpty { url }, argument)
            "current" -> dom.ref(current)
            "moduleMap" -> {
                require(argument.length in 1..8192 && value.length <= 8192)
                require(value.isHttpUrl() && imports.size < 512)
                if (argument !in imports) imports[argument] = value
                ""
            }
            "moduleURL" -> moduleUrl(argument, value)
            "queueScript" -> queueScript(node, argument, value)
            "inlineScript" -> {
                budget.script()
                if (rules.inline(dom.script(node), argument)) "1" else ""
            }
            "moduleSource" -> {
                budget.script()
                val credentials = moduleCredentials[argument] ?: Credentials.SAME_ORIGIN
                val request = ResourceRequest(Destination.MODULE, credentials = credentials, dynamic = true)
                response(argument, request) ?: run {
                    moduleCredentials.remove(argument)
                    error("Module unavailable")
                }
            }
            "stylesheet" -> {
                val loaded = dom.stylesheet(node) { element ->
                    response(argument, element.resourceRequest(Destination.STYLE))?.also { budget.charge(it.length) }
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
        budget.charge(result.length)
        return result
    }

    var previewResult: String = ""
        private set

    private fun loadStyle(address: String, request: ResourceRequest): String? =
        response(address, request)?.also { budget.charge(it.length) }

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
