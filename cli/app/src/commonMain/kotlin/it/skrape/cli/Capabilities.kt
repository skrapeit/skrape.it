package it.skrape.cli

import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.CoreCliktCommand
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.option
import kotlinx.serialization.json.*

internal class Capabilities(private val root: Skrape) : CoreCliktCommand("capabilities") {
    private val json by option("--json", help = "Print JSON (the default)").flag()

    private val required by value("--require", help = "Fail if html, http, dom or session is unavailable")

    override fun help(context: Context): String = "Show supported inputs, operations, versions and limits in JSON."

    override fun run() {
        val provider = browser()
        val available = when (required) {
            null, "html" -> true
            "http" -> networkEnabled
            "dom" -> provider.render != null
            "session" -> provider.session != null
            else -> throw InputFailure(InputError.INVALID_INPUT)
        }
        if (available) {
            writeText("${capabilities(provider)}\n")
        } else {
            val hint = if (required == "http") "Use the HTTP build or pass a saved HTML file."
            else "DOM: ${provider.reason}. Use a saved page or check the worker and host isolation."
            root.exit = preflight("CAPABILITY_UNAVAILABLE", hint = hint)
        }
    }
}

private fun capabilities(provider: BrowserProvider): JsonObject = buildJsonObject {
    put("cliVersion", CLI_VERSION)
    put("parserVersion", parserVersion)
    put("jobVersion", 1)
    put("recipeVersion", 1)
    put("resultVersion", 1)
    put("diagnosticVersion", 1)
    val commands = strings("extract", "run", "capabilities", "replay", "explain", "validate", "test", "diff", "inspect", "mcp", "listing")
    put("commands", if (domPackaged) JsonArray(commands + strings("session", "shell")) else commands)
    putJsonObject("listing") {
        put("experimental", true)
        put("listingVersion", 1)
        put("pages", LISTING_PAGES)
        put("requests", if (networkEnabled) LISTING_REQUESTS else 0)
        put("decodedBytes", LISTING_BYTES)
        put("timeoutMillis", LISTING_MILLIS)
    }
    putJsonObject("mcp") {
        put("transport", "stdio")
        put("protocolVersion", MCP_VERSION)
        put("network", networkEnabled)
        if (networkEnabled) {
            put("grantVersion", GRANT_VERSION)
            put("maxCalls", MAX_GRANT_CALLS)
            put("maxAgeSeconds", MAX_AGE_SECONDS)
        }
        put("documents", MCP_DOCUMENTS)
        put("jobSources", MAX_REFRESH_SOURCES)
        put("jobVersion", 1)
        put("requestBytes", DEFINITION_BYTES)
        put("resultBytes", MCP_RESULT_BYTES)
    }
    put("inputs", if (networkEnabled) strings("stdin", "file", "job", "url") else strings("stdin", "file", "job"))
    putJsonArray("formats") { Format.entries.forEach { add(it.name.lowercase()) } }
    put("operations", strings("css", "text", "attr"))
    put("conversions", strings("string", "uint", "url"))
    put("expect", strings("one", "optional", "many"))
    put("encoding", "UTF-8")
    put("network", networkEnabled)
    if (networkEnabled) putJsonObject("http") {
        put("grant", "--allow-network")
        put("scope", "same-origin")
        put("requests", REQUEST_LIMIT)
        put("timeoutSeconds", HTTP_SECONDS)
        put("transportBytes", RESPONSE_BYTES)
    }
    put("browser", provider.render != null)
    putJsonObject("dom") {
        put("reason", provider.reason)
        put("layout", provider.layout)
        put("plans", provider.render != null)
        put("session", provider.session != null)
        if (provider.shell != null) put("maxSessions", MAX_SESSIONS)
        put("maxSteps", MAX_STEPS)
        put("workerSha256", provider.identity)
        put("network", provider.visit != null)
    }
    put("compactChecks", strings("--require-field", "--require-one"))
    put("evidence", true)
    put("replay", true)
    put("savedRunVersion", 1)
    put("handoffVersion", 1)
    putJsonObject("limits") {
        put("documentBytes", DOCUMENT_BYTES)
        put("definitionBytes", DEFINITION_BYTES)
        put("sources", Job.MAX_SOURCES)
        put("savedResultBytes", RESULT_BYTES)
        put("evidencePage", PAGE_SIZE)
        put("inspectionCandidates", INSPECT_COUNT)
        put("inspectionBytes", INSPECT_BYTES)
        evaluationLimits().forEach { (name, value) -> put(name, value) }
    }
}

private fun strings(vararg values: String): JsonArray = JsonArray(values.map(::JsonPrimitive))
