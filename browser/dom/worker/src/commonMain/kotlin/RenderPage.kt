package it.skrape.script.host

import it.skrape.browser.protocol.WorkerWire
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
    inspection: () -> Int = { 0 },
    animationRead: String? = null,
    next: ((List<String>, (Int) -> String) -> List<String>)? = null,
): List<String> {
    PageHost(url, engine, resources, exchange = exchange, animationRead = animationRead).use { host ->
        val parser = Parser(HtmlTreeBuilder()).apply {
            scriptingEnabled = true
            externalScripts = true
            scriptHandler = host::execute
            if (resources.policy != null) {
                linkHandler = host::stylesheet
                metaHandler = host::meta
                allowBase = host::allowBase
            }
        }
        val document = parser.parseInput(html, url)
        if (resources.policy == null && next == null && inspection() == WorkerWire.PREVIEW && host.destination == null) {
            host.loadStylesheets(document)
        }
        fun frame(kind: String, finalUrl: String): List<String> {
            val mode = inspection()
            val preview = if (mode == WorkerWire.PREVIEW) Preview() else null
            return listOfNotNull(
                kind, host.consumed.toString(), host.destination.orEmpty(),
                validatedAddress(finalUrl), document.snapshotHtml(), host.errors.joinToString("\n"),
                if (mode != 0) host.layout(document, preview) else null,
                preview?.finish(),
                preview?.let { host.previewResult },
            )
        }
        val resume = next?.let { receive -> { address: String -> receive(frame("frame", address), host::animationFrame) } }
        return frame("done", host.snapshot(document, steps, resume))
    }
}
