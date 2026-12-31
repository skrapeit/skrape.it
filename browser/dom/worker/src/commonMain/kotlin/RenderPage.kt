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
    profile: WorkerProfile? = null,
    next: ((List<String>, (Int) -> String) -> List<String>)? = null,
): List<String> {
    val page = profile.during(WorkerStage.INIT) {
        PageHost(url, profile?.instrument(engine) ?: engine, resources, exchange = exchange, animationRead = animationRead)
    }
    page.use { host ->
        val document = profile.during(WorkerStage.PARSE) {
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
            val parsed = parser.parseInput(html, url)
            if (resources.policy == null && next == null && inspection() == WorkerWire.PREVIEW && host.destination == null) {
                host.loadStylesheets(parsed)
            }
            parsed
        }
        fun frame(kind: String, finalUrl: String): List<String> = profile.during(WorkerStage.SERIALIZE) {
            val mode = inspection()
            val preview = if (mode == WorkerWire.PREVIEW) Preview() else null
            listOfNotNull(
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
