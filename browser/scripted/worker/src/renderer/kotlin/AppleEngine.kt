@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package it.skrape.script.host

import kotlinx.cinterop.staticCFunction
import it.skrape.script.nativeapi.skrape_open_apple
import it.skrape.script.port.HostBridge
import it.skrape.script.port.JavaScriptEngine
import it.skrape.script.port.JavaScriptRealm

internal object AppleEngine : JavaScriptEngine {
    override fun open(host: HostBridge): JavaScriptRealm =
        NativeRealm(host) { skrape_open_apple(it, staticCFunction(::dispatch)) }
}
