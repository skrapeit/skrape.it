package it.skrape.script.host

import it.skrape.internal.parser.nodes.*
import it.skrape.script.port.HostBridge
import it.skrape.script.port.JavaScriptEngine
import it.skrape.script.port.JavaScriptRealm
import it.skrape.script.port.ResourceLoader
import it.skrape.script.port.Script
import it.skrape.script.port.ScriptKind
import it.skrape.script.port.ModuleEngine
import it.skrape.script.port.ModuleRealm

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
    private data class Pending(val element: Element, val source: Script, val module: Boolean)
    private enum class Phase { PARSING, FINISHING, FINISHED, CLOSED }

    private val dom = DomBridge()
    private val entries = mutableSetOf<String>()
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
    var scripts = 0
        private set
    var served = 0
        private set
    var blocked = 0
        private set

    private fun record(error: String) {
        if (failures.size < 64) failures.add(error.take(1024))
    }

    private fun response(address: String): String? {
        budget.request()
        val body = resources.get(address)
        if (body == null) blocked++ else served++
        return body
    }

    fun execute(document: Document, element: Element): String {
        check(phase == Phase.PARSING)
        budget.check()
        val type = element.attr("type").substringBefore(';').trim().lowercase()
        val module = type == "module" && engine is ModuleEngine
        if (!module && (type !in classicTypes || element.hasAttr("nomodule"))) return ""
        val external = element.hasAttr("src")
        val source = if (external) {
            val name = try {
                resolver.resolve(url, element.attr("src"))
            } catch (_: IllegalArgumentException) {
                blocked++
                return ""
            }
            if (module && !entries.add(name)) return ""
            Script(response(name) ?: return "", name, ScriptKind.EXTERNAL)
        } else {
            Script(element.data(), if (module) url else "inline.js", ScriptKind.INLINE)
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
        return writes.toString()
    }

    private fun prepare(document: Document) {
        dom.attach(document)
        if (realm == null) {
            val instance = engine.open(this)
            realm = instance
            if (exchange != null) instance.evaluate(sessionSetup)
            instance.evaluate(bootstrap)
            budget.check()
        }
    }

    private fun evaluate(script: Script, module: Boolean = false) {
        try {
            if (module) (realm as ModuleRealm).evaluateModule(script) else checkNotNull(realm).evaluate(script)
        } catch (failure: Exception) {
            if (strict) throw failure
            record(failure.toString().substringBefore('\n'))
        } finally {
            // Callback failures may have been caught by JavaScript.
            budget.check()
        }
    }

    private fun runScript(job: Pending) {
        current = job.element.takeUnless { job.module }
        writes.clear()
        scripts++
        try {
            evaluate(job.source, job.module)
        } finally {
            current = null
        }
    }

    override fun call(operation: String, node: Int, argument: String, value: String): String {
        check(phase == Phase.PARSING || phase == Phase.FINISHING)
        budget.call()
        budget.charge(argument.length)
        budget.charge(value.length)
        val result = when (operation) {
            "url" -> url
            "cookies", "setCookie" -> checkNotNull(exchange)(operation, argument)
            "navigate" -> {
                check(exchange != null && phase == Phase.FINISHING)
                destination = resolver.resolve(url, argument)
                ""
            }
            "snapshotURL" -> { snapshotUrl = argument; "" }
            "resolve" -> resolver.resolve(value.ifEmpty { url }, argument)
            "current" -> dom.ref(current)
            "moduleURL" -> {
                require(engine is ModuleEngine && argument.length <= 8192)
                require(argument.startsWith("./") || argument.startsWith("../") || argument.startsWith("/") ||
                    argument.startsWith("https://") || argument.startsWith("http://"))
                val base = value.takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: url
                resolver.resolve(base, argument).also { require(it.length <= 8192 && it.none { c -> c <= ' ' }) }
            }
            "moduleSource" -> {
                require(engine is ModuleEngine)
                budget.script()
                response(argument) ?: error("Module unavailable")
            }
            "net" -> response(argument)?.let { "200$it" }.orEmpty()
            "blocked" -> { blocked++; "" }
            "error" -> { record(argument); "" }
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

    fun finish() = finish(emptyList())

    fun snapshot(document: Document, steps: List<String>): String {
        prepare(document)
        val initial = if (exchange == null) emptyList() else listOf("drainTasks(250)")
        finish(initial + steps + "bridge('snapshotURL',0,String(location.href),'')")
        consumed = (consumed - initial.size).coerceIn(0, steps.size)
        return snapshotUrl
    }

    private fun finish(steps: List<String>) {
        check(phase == Phase.PARSING)
        phase = Phase.FINISHING
        try {
            if (realm == null) return
            if (late.any { it.module }) evaluate(interactive)
            late.forEach(::runScript)
            evaluate(events)
            evaluate(timers)
            for (step in steps) {
                if (destination != null) break
                budget.script()
                budget.charge(step.length)
                checkNotNull(realm).evaluate(Script(step, "action.js", ScriptKind.HOST))
                budget.check()
                consumed++
                evaluate(if (exchange == null) timers else sessionTimers)
            }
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
        dom.clear()
        owned?.close()
    }

    private companion object {
        val classicTypes = setOf("", "text/javascript", "application/javascript", "text/ecmascript", "application/ecmascript")
        val interactive = Script("document.readyState='interactive'", "interactive.js", ScriptKind.HOST)
        val events = Script("endOfPage()", "events.js", ScriptKind.HOST)
        val sessionSetup = Script("globalThis.__pageSession=true", "session.js", ScriptKind.HOST)
        val sessionTimers = Script("drainTasks(250)", "timers.js", ScriptKind.HOST)
        val timers = Script("drainTasks(50)", "timers.js", ScriptKind.HOST)
    }
}
