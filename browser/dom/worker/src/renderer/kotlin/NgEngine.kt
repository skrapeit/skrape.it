@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package it.skrape.script.host

import kotlinx.cinterop.*
import it.skrape.script.nativeapi.*
import it.skrape.script.port.HostBridge
import it.skrape.script.port.JavaScriptRealm
import it.skrape.script.port.ModuleEngine

internal object NgEngine : ModuleEngine {
    override fun open(host: HostBridge): JavaScriptRealm =
        NativeRealm(host, precompiled = bootstrapScript) { skrape_open(it, staticCFunction(::dispatch)) }
}
