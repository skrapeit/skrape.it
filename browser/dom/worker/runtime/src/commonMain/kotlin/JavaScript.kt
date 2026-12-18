package it.skrape.script.port

/** A factory may be shared. Each page requires an independent global scope and job queue. */
fun interface JavaScriptEngine {
    fun open(host: HostBridge): JavaScriptRealm
}

/** Synchronous, page-local dispatch for the JS bootstrap's bridge(op, node, arg, value). */
interface HostBridge {
    fun fetch(url: String): Resource?
    fun call(operation: String, node: Int, argument: String, value: String): String
}

/** Execute classic scripts and modules in order and drain pending promise jobs before returning.
 * A failed evaluation throws. Closing releases the VM, callbacks and all page state.
 */
interface JavaScriptRealm : AutoCloseable {
    fun bootstrap()
    fun evaluate(script: Script)
    override fun close()
}

class Script(val source: String, val name: String, val module: Boolean = false)

sealed interface Resource {
    class Text(val body: String) : Resource

    /** Raw worker frame. The first byte identifies WASM or opaque data. */
    class Binary(val frame: ByteArray) : Resource
}
