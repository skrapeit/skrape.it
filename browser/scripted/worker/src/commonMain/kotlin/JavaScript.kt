package it.skrape.script.port

/** A factory may be shared. Each page requires an independent global scope and job queue. */
internal fun interface JavaScriptEngine {
    fun open(host: HostBridge): JavaScriptRealm
}

/** Synchronous, page-local dispatch for the JS bootstrap's bridge(op, node, arg, value). */
internal fun interface HostBridge {
    fun call(operation: String, node: Int, argument: String, value: String): String
}

/** Execute classic scripts in order and drain pending promise jobs before returning.
 * A failed evaluation throws. Closing releases the VM, callbacks and all page state.
 */
internal interface JavaScriptRealm : AutoCloseable {
    fun evaluate(script: Script)
    override fun close()
}

/** Reuse is a hint for immutable compiled code. Page data and live globals must stay local. */
internal data class Script(
    val source: String,
    val name: String,
    val kind: ScriptKind,
)

internal enum class ScriptKind { HOST, INLINE, EXTERNAL }

/** An optional host capability, independent of the classic-script adapter contract. */
internal interface ModuleEngine : JavaScriptEngine
internal interface ModuleRealm : JavaScriptRealm {
    fun evaluateModule(script: Script)
}

/** A missing entry is unavailable. The host never falls back to live network access. */
internal fun interface ResourceLoader {
    fun get(absoluteUrl: String): String?
}
