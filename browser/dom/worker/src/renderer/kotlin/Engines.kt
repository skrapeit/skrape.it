package it.skrape.script.host

import it.skrape.script.port.JavaScriptEngine

/** Only this composition root knows which adapters were linked. */
internal fun engineFor(id: String): JavaScriptEngine = when (id) {
    "jsc" -> AppleEngine.also { require(appleAvailable) }
    "ng" -> NgEngine
    else -> error("unknown engine")
}
