package it.skrape.script.host

import it.skrape.internal.parser.HtmlTreeBuilder
import it.skrape.internal.parser.Parser
import it.skrape.script.port.ResourceLoader
import it.skrape.script.port.Script
import it.skrape.script.port.ScriptKind
import kotlin.test.assertEquals

/** The six trusted tree-construction cases contain elements, attributes and text only. */
internal fun checkTree(engine: it.skrape.script.port.JavaScriptEngine, id: String, input: String, expected: String) {
    val url = "https://example.test/"
    PageHost(
        url, engine, ResourceLoader { null },
        UrlResolver { _, ref -> ref },
        Script(HOST_JS, "host.js", ScriptKind.HOST),
        strict = true,
    ).use { host ->
        val parser = Parser(HtmlTreeBuilder()).apply {
            scriptingEnabled = true
            scriptHandler = host::execute
        }
        val document = parser.parseInput(input, url)
        host.finish()
        val output = mutableListOf<String>()
        document.childNodes.forEach { project(it, "| ", output) }
        assertEquals(expected, output.joinToString("\n"), id)
    }
}
