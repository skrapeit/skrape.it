package it.skrape.script.host

import it.skrape.internal.parser.HtmlTreeBuilder
import it.skrape.internal.parser.Parser
import it.skrape.script.port.JavaScriptEngine

/** Parse one document, run the actions in its realm and return the bounded worker fields. */
internal fun renderPage(
    url: String,
    html: String,
    steps: List<String>,
    engine: JavaScriptEngine,
    resources: ResourceLoader,
    exchange: (String, String) -> String,
): List<String> {
    PageHost(url, engine, resources, exchange = exchange).use { host ->
        val parser = Parser(HtmlTreeBuilder()).apply {
            scriptingEnabled = true
            externalScripts = true
            scriptHandler = host::execute
        }
        val document = parser.parseInput(html, url)
        val finalUrl = host.snapshot(document, steps)
        return listOf(
            "done", host.consumed.toString(), host.destination.orEmpty(),
            validatedAddress(finalUrl), document.snapshotHtml(), host.errors.joinToString("\n"),
        )
    }
}
