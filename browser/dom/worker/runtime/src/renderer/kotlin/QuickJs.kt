@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package it.skrape.script.runtime

import kotlinx.cinterop.*
import it.skrape.script.nativeapi.*
import it.skrape.script.port.*

private fun CPointer<ScriptCall>.argument(index: Int): String {
    if (skrape_length(this, index) == 0) return ""
    val chars = checkNotNull(skrape_arg(this, index))
    return CharArray(skrape_length(this, index)) { chars[it].toInt().toChar() }.concatToString()
}

private fun CPointer<ScriptCall>.answer(text: String) {
    val buffer = if (text.isEmpty()) charArrayOf('\u0000') else text.toCharArray()
    buffer.usePinned { skrape_answer(this, it.addressOf(0).reinterpret(), text.length) }
}

private fun CPointer<ScriptCall>.answer(resource: Resource?) = when (resource) {
    null -> answer("")
    is Resource.Text -> answer("+${resource.body}")
    is Resource.Binary -> resource.frame.usePinned { skrape_bytes(this, it.addressOf(0), resource.frame.size) }
}

private fun dispatch(owner: COpaquePointer?, call: CPointer<ScriptCall>?, node: Int) {
    // No Kotlin exception may unwind through JS_Eval. A missing reply becomes a JS exception.
    try {
        val host = checkNotNull(owner).asStableRef<HostBridge>().get()
        val args = checkNotNull(call)
        val operation = args.argument(0)
        val argument = args.argument(1)
        when (operation) {
            "net" -> args.answer(host.fetch(argument, args.argument(2)))
            else -> args.answer(host.call(operation, node, argument, args.argument(2)))
        }
    } catch (_: Throwable) {
        return
    }
}

public class QuickJs(private val extended: Boolean = false) : JavaScriptEngine {
    override fun open(host: HostBridge): JavaScriptRealm = NativeRealm(host, extended)
}

private class NativeRealm(host: HostBridge, extended: Boolean) : JavaScriptRealm {
    private val owner = StableRef.create(host)
    private var engine: CPointer<ScriptEngine>? = skrape_open(
        owner.asCPointer(), staticCFunction(::dispatch), if (extended) 1 else 0,
    ) ?: run {
        owner.dispose()
        error("Cannot initialize native JavaScript engine")
    }

    // A null source selects the trusted build-time bytecode. Page scripts always provide source.
    override fun bootstrap() = evaluate(null, "host.js", false)

    override fun evaluate(script: Script) = evaluate(script.source, script.name, script.module)

    private fun evaluate(source: String?, name: String, module: Boolean) = memScoped {
        val bytes = source?.cstr
        val length = bytes?.let { it.size - 1 } ?: 0
        val error = skrape_eval(checkNotNull(engine), bytes?.ptr, length, name.cstr.ptr, if (module) 1 else 0)
        if (error != null) error(error.toKString())
    }

    override fun close() {
        val handle = engine ?: return
        engine = null
        skrape_close(handle)
        owner.dispose()
    }
}
