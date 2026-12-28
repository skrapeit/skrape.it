package it.skrape.cli

import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.CoreCliktCommand
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.option
import kotlinx.serialization.json.*

internal class Capabilities : CoreCliktCommand("capabilities") {
    private val json by option("--json", help = "Print JSON (the default)").flag()

    override fun help(context: Context): String = "Show supported inputs, operations, versions and limits in JSON."

    override fun run() {
        writeText("${capabilities()}\n")
    }
}

private fun capabilities(): JsonObject = buildJsonObject {
    put("cliVersion", CLI_VERSION)
    put("parserVersion", parserVersion)
    put("jobVersion", 1)
    put("recipeVersion", 1)
    put("resultVersion", 1)
    put("diagnosticVersion", 1)
    put("commands", strings("extract", "run", "capabilities"))
    put("inputs", strings("stdin", "file", "job"))
    putJsonArray("formats") { Format.entries.forEach { add(it.name.lowercase()) } }
    put("operations", strings("css", "text", "attr"))
    put("conversions", strings("string", "uint", "url"))
    put("expect", strings("one", "optional", "many"))
    put("encoding", "UTF-8")
    put("network", false)
    put("browser", false)
    put("evidence", false)
    put("replay", false)
    putJsonObject("limits") {
        put("documentBytes", DOCUMENT_BYTES)
        put("definitionBytes", DEFINITION_BYTES)
        put("sources", Job.MAX_SOURCES)
        evaluationLimits().forEach { (name, value) -> put(name, value) }
    }
}

private fun strings(vararg values: String): JsonArray = JsonArray(values.map(::JsonPrimitive))
