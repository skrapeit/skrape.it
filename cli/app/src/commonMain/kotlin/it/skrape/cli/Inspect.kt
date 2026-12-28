package it.skrape.cli

import com.github.ajalt.clikt.core.*
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.arguments.optional
import com.github.ajalt.clikt.parameters.options.*
import kotlinx.serialization.json.*

internal const val DEFAULT_COUNT = 12
internal const val DEFAULT_BYTES = 4096
internal val skuPattern = Regex("[A-Za-z0-9._-]{1,64}")
internal val candidateLimits = 1..INSPECT_COUNT
internal val inspectionLimits = 256..INSPECT_BYTES

internal class Inspect(private val root: Skrape) : CoreCliktCommand("inspect") {
    private val file by argument("FILE").optional()
    private val limit by value("--limit", help = "Maximum suggestions (1 to 24, default 12)")
    private val bytes by value("--max-bytes", help = "Output budget including newline (256 to 16384, default 4096)")
    private val selected by value("--sku", help = "Require this exact SKU for offer comparisons")
    private val json by option("--json", help = "Print JSON (default)").flag()

    override fun help(context: Context) = "Inspect inert HTML for bounded selector suggestions. Never execute scripts."

    override fun run() {
        val count = budget(limit, DEFAULT_COUNT, candidateLimits)
        val maximum = budget(bytes, DEFAULT_BYTES, inspectionLimits)
        val sku = selected
        if (sku != null && !skuPattern.matches(sku)) throw InputFailure(InputError.INVALID_INPUT)
        val path = file
        if (path?.contains("://") == true) {
            root.exit = preflight("CAPABILITY_UNAVAILABLE")
            return
        }
        val html = if (path == null || path == "-") readStdin() else readFile(path, DOCUMENT_BYTES)
        val report = inspectDocument(html, sku, count, maximum)
        writeText("$report\n")
        root.exit = if (report["incomplete"] == JsonPrimitive(true)) 3 else 0
    }

    private fun budget(raw: String?, default: Int, allowed: IntRange): Int {
        if (raw == null) return default
        return raw.toIntOrNull()?.takeIf { it in allowed } ?: throw InputFailure(InputError.INVALID_LIMIT)
    }
}
