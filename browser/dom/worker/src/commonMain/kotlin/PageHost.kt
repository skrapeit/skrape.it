package it.skrape.script.host

import it.skrape.internal.parser.nodes.*
import it.skrape.script.port.HostBridge
import it.skrape.script.port.JavaScriptEngine
import it.skrape.script.port.JavaScriptRealm
import it.skrape.script.port.ResourceLoader
import it.skrape.script.port.Script
import it.skrape.script.port.ModuleEngine
import it.skrape.script.port.ModuleRealm
import kotlin.io.encoding.Base64
import kotlin.uuid.Uuid

// The synchronous bridge transports strings. Map each byte to a single code unit.
private fun ByteArray.binaryString() = CharArray(size) { this[it].toUByte().toInt().toChar() }.concatToString()

private fun String.binaryBytes() = ByteArray(length) { this[it].code.toByte() }

/** The embedding platform resolves URLs. Resolution alone never authorizes a request. */
internal fun interface UrlResolver {
    fun resolve(base: String, reference: String): String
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
    private val resolver: UrlResolver,
    private val bootstrap: Script,
    private val strict: Boolean = false,
    private val budget: PageBudget = PageBudget(),
    private val exchange: ((String, String) -> String)? = null,
) : HostBridge, AutoCloseable {
    private data class Pending(val element: Element, val source: Script?, val module: Boolean)
    private enum class Phase { PARSING, FINISHING, FINISHED, CLOSED }

    private val dom = DomBridge()
    private val entries = mutableSetOf<String>()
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

    private fun response(address: String): String? {
        budget.request()
        return resources.get(address)
    }

    fun execute(document: Document, element: Element): String {
        check(phase == Phase.PARSING)
        budget.check()
        if (destination != null) return ""
        val type = element.attr("type").substringBefore(';').trim().lowercase()
        val module = type == "module"
        if (type == "importmap" && engine is ModuleEngine && !element.hasAttr("src")) {
            prepare(document)
            budget.script()
            runScript(Pending(element, registerImports, false))
            return ""
        }
        when {
            module && engine !is ModuleEngine -> return ""
            !module && type !in classicTypes -> return ""
            !module && engine is ModuleEngine && element.hasAttr("nomodule") -> return ""
        }
        val external = element.hasAttr("src")
        val source = if (external) {
            val name = try {
                resolver.resolve(document.baseUri, element.attr("src"))
            } catch (_: IllegalArgumentException) {
                return ""
            }
            if (module && !entries.add(name)) return ""
            Script(response(name) ?: return "", name)
        } else {
            Script(element.data(), if (module) document.baseUri else "inline.js")
        }
        if (source.source.isBlank()) return ""
        budget.script()
        budget.charge(source.source.length)
        prepare(document)
        val pending = Pending(element, source, module)
        if (module || (external && (element.hasAttr("defer") || element.hasAttr("async")))) {
            late.add(pending)
            return ""
        }
        runScript(pending)
        // The parser resumes outside the bridge and may insert or reparent elements.
        dom.invalidateTree()
        return writes.toString()
    }

    private fun prepare(document: Document) {
        dom.attach(document)
        if (realm == null) {
            val instance = engine.open(this)
            realm = instance
            instance.evaluate(bootstrap)
            budget.check()
        }
    }

    private fun evaluate(script: Script, module: Boolean = false): Boolean {
        try {
            if (module) (realm as ModuleRealm).evaluateModule(script) else checkNotNull(realm).evaluate(script)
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
        current = job.element.takeUnless { job.module }
        writes.clear()
        try {
            return job.source?.let { evaluate(it, job.module) } ?: false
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
            "module" -> {
                require(engine is ModuleEngine)
                Script(value, element.baseUri.ifEmpty { url })
            }
            "src" -> value.takeIf(String::isNotEmpty)?.let { address ->
                response(address)?.let { text ->
                    budget.charge(text.length)
                    Script(text, address)
                }
            }
            else -> error("Invalid script type")
        }
        dynamic.addLast(Pending(element, source, kind == "module"))
        return ""
    }

    private fun moduleUrl(specifier: String, referrer: String): String {
        require(engine is ModuleEngine && specifier.length <= 8192)
        val base = referrer.takeIf { it.isHttpUrl() } ?: url
        val path = when {
            specifier.isHttpUrl() || specifier.startsWith("/") || specifier.startsWith("./") ||
                specifier.startsWith("../") -> resolver.resolve(base, specifier)
            else -> {
                val key = imports.keys.asSequence().filter { it == specifier || it.endsWith('/') && specifier.startsWith(it) }
                    .maxByOrNull(String::length) ?: error("Unknown module")
                val target = imports.getValue(key)
                if (specifier == key) target else resolver.resolve(target, specifier.removePrefix(key)).also {
                    require(it.startsWith(target)) { "Module escaped prefix" }
                }
            }
        }
        require(path.isHttpUrl() && path.length <= 8192 && path.none { it <= ' ' })
        return path
    }

    private fun String.isHttpUrl(): Boolean = startsWith("https://") || startsWith("http://")

    override fun call(operation: String, node: Int, argument: String, value: String): String {
        check(phase == Phase.PARSING || phase == Phase.FINISHING)
        budget.call()
        budget.charge(argument.length)
        budget.charge(value.length)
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
                destination = resolver.resolve(url, argument)
                ""
            }
            "snapshotURL" -> {
                snapshotUrl = argument
                ""
            }
            "resolve" -> resolver.resolve(value.ifEmpty { url }, argument)
            "current" -> dom.ref(current)
            "moduleSupport" -> if (engine is ModuleEngine) "1" else "0"
            "moduleMap" -> {
                require(engine is ModuleEngine && argument.length in 1..8192 && value.length <= 8192)
                require(value.isHttpUrl() && imports.size < 512)
                if (argument !in imports) imports[argument] = value
                ""
            }
            "moduleURL" -> moduleUrl(argument, value)
            "queueScript" -> queueScript(node, argument, value)
            "inlineScript" -> {
                budget.script()
                ""
            }
            "moduleSource" -> {
                require(engine is ModuleEngine)
                budget.script()
                response(argument) ?: error("Module unavailable")
            }
            "stylesheet" -> {
                val loaded = dom.stylesheet(node) { response(argument)?.also { budget.charge(it.length) } }
                if (loaded) "1" else ""
            }
            "net" -> response(argument)?.let { "200$it" }.orEmpty()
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

    fun finish() = finish {}

    fun snapshot(document: Document, steps: List<String>): String {
        if (steps.isNotEmpty()) prepare(document)
        finish { runtime ->
            for (step in steps) {
                if (destination != null) break
                budget.script()
                budget.charge(step.length)
                runtime.evaluate(Script(step, "action.js"))
                budget.check()
                consumed++
                drainScripts()
                if (destination == null) {
                    evaluate(sessionTimers)
                    drainScripts()
                }
            }
            if (destination == null) {
                runtime.evaluate(captureUrl)
                budget.check()
            }
        }
        return snapshotUrl
    }

    private inline fun finish(actions: (JavaScriptRealm) -> Unit) {
        check(phase == Phase.PARSING)
        phase = Phase.FINISHING
        try {
            val runtime = realm ?: return
            if (destination == null && late.any { it.module }) evaluate(interactive)
            for (script in late) {
                if (destination != null) return
                runScript(script)
            }
            drainScripts()
            if (destination == null) evaluate(events)
            drainScripts()
            if (destination == null) evaluate(if (exchange == null) timers else sessionTimers)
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
        val registerImports = Script("registerImports()", "importmap.js")
        val interactive = Script("document.readyState='interactive'", "interactive.js")
        val captureUrl = Script("bridge('snapshotURL',0,String(location.href),'')", "snapshot.js")
        val events = Script("endOfPage()", "events.js")
        val sessionTimers = Script("drainTasks(250)", "timers.js")
        val timers = Script("drainTasks(50)", "timers.js")
    }
}
