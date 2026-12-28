package it.skrape.cli

import kotlinx.serialization.json.*
import kotlin.uuid.Uuid

internal enum class Format { JSON, JSONL, TABLE }

internal expect fun writeText(text: String, error: Boolean = false)

internal class OutputFailure : Exception()

internal fun preflight(code: String, pointer: String = "", source: String? = null): Int {
    val diagnostic = buildJsonObject {
        put("diagnosticVersion", 1)
        put("phase", "preflight")
        put("code", code)
        put("pointer", pointer)
        source?.let { put("source", it) }
        put("retryable", false)
    }
    writeText("$diagnostic\n", error = true)
    return 2
}

// Stream one bounded source at a time, keeping only the counters for the final summary.
internal class Report(private val format: Format) {
    private val run = "r${Uuid.random()}"
    private var total = 0
    private var unresolved = 0
    private var failed = 0
    private var partial = false

    fun evaluated(source: String, evaluation: Evaluation, capture: JsonObject? = null) {
        val diagnostics = evaluation.diagnostics.map { issue ->
            diagnostic(source, issue.code.name, issue)
        }
        record(source, evaluation.rows, diagnostics, evaluation.complete, capture)
    }

    fun failure(source: String, code: String, capture: JsonObject? = null) {
        record(source, emptyList(), listOf(diagnostic(source, code)), complete = false, capture = capture)
    }

    private fun record(
        source: String,
        rows: List<JsonObject>,
        diagnostics: List<JsonObject>,
        complete: Boolean,
        capture: JsonObject?,
    ) {
        val status = when {
            !complete && rows.isEmpty() -> {
                failed++
                "failed"
            }
            diagnostics.isNotEmpty() -> {
                unresolved++
                "needs_review"
            }
            else -> "ok"
        }
        if (!complete) partial = true
        for (issue in diagnostics) writeText("$issue\n", error = true)
        val result = buildJsonObject {
            put("resultVersion", 1)
            put("kind", "source")
            put("run", run)
            put("source", source)
            put("status", status)
            put("coverage", if (complete) "complete" else "partial")
            put("rows", JsonArray(rows))
            put("diagnostics", JsonArray(diagnostics))
            put("evidence", JsonArray(emptyList()))
            put("evidenceTruncated", false)
            capture?.let { put("capture", it) }
        }
        when (format) {
            Format.JSON -> {
                writeText(if (total == 0) """{"results":[""" else ",")
                writeText(result.toString())
            }
            Format.JSONL -> writeText("$result\n")
            Format.TABLE -> {
                if (total == 0) writeText("Source\tStatus\tRow\tField\tValue\n")
                if (rows.isEmpty()) writeText("$source\t$status\t-\t-\t-\n")
                for ((index, row) in rows.withIndex()) {
                    if (row.isEmpty()) writeText("$source\t$status\t${index + 1}\t-\t-\n")
                    for ((key, value) in row) {
                        writeText("$source\t$status\t${index + 1}\t$key\t$value\n")
                    }
                }
            }
        }
        total++
    }

    fun finish(): Int {
        val exit = when {
            failed == total -> 4
            failed + unresolved > 0 -> 3
            else -> 0
        }
        val coverage = if (partial) "partial" else "complete"
        val summary = buildJsonObject {
            put("resultVersion", 1)
            put("kind", "summary")
            put("run", run)
            put("total", total)
            put("unresolved", unresolved)
            put("failed", failed)
            put("coverage", coverage)
            put("exit", exit)
        }
        when (format) {
            Format.JSON -> writeText("],\"summary\":$summary}\n")
            Format.JSONL -> writeText("$summary\n")
            Format.TABLE -> writeText("Total $total\tUnresolved $unresolved\tFailed $failed\tCoverage $coverage\tExit $exit\n")
        }
        return exit
    }
}

private fun diagnostic(source: String, code: String, issue: Diagnostic? = null): JsonObject = buildJsonObject {
    put("diagnosticVersion", 1)
    put("phase", "run")
    put("code", code)
    put("source", source)
    issue?.row?.let { put("row", it) }
    issue?.field?.let { put("field", it) }
    issue?.matched?.let { put("matched", it) }
    put("retryable", false)
}
