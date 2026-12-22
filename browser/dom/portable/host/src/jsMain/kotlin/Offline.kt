package it.skrape.script.host

import it.skrape.script.port.JavaScriptEngine
import it.skrape.script.port.JavaScriptRealm
import it.skrape.script.port.Script

private val globals: dynamic get() = js("globalThis")

private val engine = JavaScriptEngine { host ->
    object : JavaScriptRealm {
        override fun bootstrap() {
            // The offline realm cannot import URLs or access platform entropy.
            var blobId = 0
            globals.bridge = { operation: String, node: Int, key: String, value: String ->
                when (operation) {
                    "net" -> ""
                    "blobId" -> (++blobId).toString()
                    else -> host.call(operation, node, key, value)
                }
            }
            globals.installDom()
        }

        override fun evaluate(script: Script) {
            require(!script.module) { "Module scripts need the native renderer" }
            globals.eval(script.source)
        }

        override fun close() { globals.bridge = null }
    }
}

private fun render(html: String, actions: Array<String>): String {
    val result = renderPage(
        "https://inline.invalid/", html, actions.asList(), engine,
        resources = ResourceLoader { _, _ -> null },
        exchange = { _, _ -> "" },
    )
    check(result[2].isEmpty()) { "Navigation is unavailable offline" }
    check(result[5].isEmpty()) { result[5] }
    return result[4]
}

fun main() {
    globals.renderOffline = ::render
    globals.isCloneContainer = js(
        "(value, other) => Array.isArray(value) || Object.getPrototypeOf(value) === Object.getPrototypeOf(other)",
    )
}
