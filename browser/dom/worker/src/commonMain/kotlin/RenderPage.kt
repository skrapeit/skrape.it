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
    next: ((List<String>) -> List<String>)? = null,
): List<String> {
    PageHost(url, engine, resources, exchange = exchange).use { host ->
        val parser = Parser(HtmlTreeBuilder()).apply {
            scriptingEnabled = true
            externalScripts = true
            scriptHandler = host::execute
        }
        val document = parser.parseInput(html, url)
        fun frame(kind: String, finalUrl: String) = listOf(
            kind, host.consumed.toString(), host.destination.orEmpty(),
            validatedAddress(finalUrl), document.snapshotHtml(), host.errors.joinToString("\n"),
        )
        val resume = next?.let { receive -> { address: String -> receive(frame("frame", address)) } }
        return frame("done", host.snapshot(document, steps, resume))
    }
}
