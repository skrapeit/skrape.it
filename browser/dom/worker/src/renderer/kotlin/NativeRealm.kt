@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package it.skrape.script.host

import cnames.structs.ScriptCall
import cnames.structs.ScriptEngine
import kotlinx.cinterop.*
import it.skrape.script.nativeapi.*
import it.skrape.script.port.HostBridge
import it.skrape.script.port.Script
import it.skrape.script.port.ModuleRealm

private fun CPointer<ScriptCall>.argument(index: Int): String {
    if (skrape_length(this, index) == 0) return ""
    val chars = checkNotNull(skrape_arg(this, index))
    return CharArray(skrape_length(this, index)) { chars[it].toInt().toChar() }.concatToString()
}

internal fun dispatch(owner: COpaquePointer?, call: CPointer<ScriptCall>?, node: Int) {
    // No Kotlin exception may unwind through JS_Eval. A missing reply becomes a JS exception.
    try {
        val host = checkNotNull(owner).asStableRef<HostBridge>().get()
        val args = checkNotNull(call)
        val result = host.call(args.argument(0), node, args.argument(1), args.argument(2))
        val buffer = if (result.isEmpty()) charArrayOf('\u0000') else result.toCharArray()
        buffer.usePinned { skrape_answer(args, it.addressOf(0).reinterpret(), result.length) }
    } catch (_: Throwable) {
        return
    }
}

internal class NativeRealm(
    host: HostBridge,
    private val precompiled: Script? = null,
    open: (COpaquePointer) -> CPointer<ScriptEngine>?,
) : ModuleRealm {
    private val owner = StableRef.create(host)
    private var engine: CPointer<ScriptEngine>? = open(owner.asCPointer()) ?: run {
        owner.dispose()
        error("Cannot initialize native JavaScript engine")
    }

    override fun evaluate(script: Script) = run(script, 0)
    override fun evaluateModule(script: Script) = run(script, 1)

    private fun run(script: Script, module: Int) = memScoped {
        // Match the exact host-owned script, never its name or page-controlled text.
        val bytes = if (script === precompiled) null else script.source.cstr
        val length = bytes?.let { it.size - 1 } ?: 0
        val error = skrape_eval(checkNotNull(engine), bytes?.ptr, length, script.name.cstr.ptr, module)
        if (error != null) error(error.toKString())
    }

    override fun close() {
        val handle = engine ?: return
        engine = null
        skrape_close(handle)
        owner.dispose()
    }
}
