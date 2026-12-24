package it.skrape.script.port

/** A factory may be shared. Each page requires an independent global scope and job queue. */
public fun interface JavaScriptEngine {
    public fun open(host: HostBridge): JavaScriptRealm
}

/** Synchronous, page-local dispatch for the JS bootstrap's bridge(op, node, arg, value). */
public interface HostBridge {
    public fun fetch(url: String, options: String): Resource?
    public fun call(operation: String, node: Int, argument: String, value: String): String
}

/** Execute classic scripts and modules in order and drain pending promise jobs before returning.
 * A failed evaluation throws. Closing releases the VM, callbacks and all page state.
 */
public interface JavaScriptRealm : AutoCloseable {
    public fun bootstrap()
    public fun evaluate(script: Script)
    public override fun close()
}

public class Script(val source: String, val name: String, val module: Boolean = false)

public sealed interface Resource {
    public class Text(val body: String, val responseUrl: String? = null) : Resource

    /** Raw worker frame. The first byte identifies WASM or opaque data. */
    public class Binary(val frame: ByteArray) : Resource
}
