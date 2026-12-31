package it.skrape.cli

import kotlinx.serialization.json.*
import kotlin.uuid.Uuid

internal enum class Format { JSON, JSONL, TABLE }

internal expect fun writeText(text: String, error: Boolean = false)

internal class OutputFailure : Exception()

internal class SaveConflict : Exception()

internal fun preflight(
    code: String,
    pointer: String = "",
    source: String? = null,
    hint: String? = null,
): Int {
    val diagnostic = buildJsonObject {
        put("diagnosticVersion", 1)
        put("phase", "preflight")
        put("code", code)
        put("pointer", pointer)
        when {
            hint != null -> put("hint", hint)
            code == "CAPABILITY_UNAVAILABLE" -> put("hint", capabilityHint())
        }
        source?.let { put("source", it) }
        put("retryable", false)
    }
    writeText("$diagnostic\n", error = true)
    return 2
}

private fun capabilityHint(): String = "Run skrape capabilities --json. " + when {
    !networkEnabled && !domPackaged -> "Use a saved HTML file or choose the HTTP and DOM build for URLs and sessions."
    !networkEnabled -> "Use a local file or choose a build with HTTP for URLs."
    !domPackaged -> "Use static HTML or choose a build with domBrowser for actions and sessions."
    else -> "Check dom.reason for worker availability and use skrape extract --help for supported flags."
}

// Stream one bounded source at a time, keeping only the counters for the final summary.
internal class Report(
    private val format: Format?,
    private val archive: Archive? = null,
    private val run: String = "r${Uuid.random()}",
    private val retained: Boolean = archive != null,
    private val verify: ((JsonObject) -> Unit)? = null,
) {
    private val pending = mutableListOf<() -> Unit>()
    private var total = 0
    private var unresolved = 0
    private var failed = 0
    private var partial = false

    fun evaluate(document: Document) {
        if (archive != null && document.base != null && !document.base.safeBase()) {
            failure(document.id, document.rule, "ACQUISITION_FAILED", renderer = document.renderer, proof = document.proof)
            return
        }
        archive?.add(document)
        val evaluation = document.evaluation
        val source = document.id
        val diagnostics = evaluation.diagnostics.map { issue ->
            diagnostic(source, issue.code.name, issue)
        }
        record(source, evaluation.rows, diagnostics, evaluation.complete, document.capture, evaluation.evidence)
    }

    fun failure(
        source: String,
        rule: Recipe,
        code: String,
        capture: JsonObject? = null,
        snapshot: Snapshot? = null,
        renderer: String? = null,
        proof: ActionProof? = snapshot?.proof,
    ) {
        archive?.add(Document(source, rule, null, null, capture, renderer, proof))
        val issue = buildJsonObject {
            diagnostic(source, code).forEach { (key, value) -> put(key, value) }
            snapshot?.step?.let { put("step", it) }
            snapshot?.matched?.let { put("matched", it) }
            if (snapshot?.step != null) proof?.last?.let { put("lastObservation", it) }
        }
        record(source, emptyList(), listOf(issue), complete = false, capture = capture)
    }

    private fun record(
        source: String,
        rows: List<JsonObject>,
        diagnostics: List<JsonObject>,
        complete: Boolean,
        capture: JsonObject?,
        matches: List<MatchGroup> = emptyList(),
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
        val result = buildJsonObject {
            put("resultVersion", 1)
            put("kind", "source")
            put("run", run)
            put("source", source)
            put("status", status)
            put("coverage", if (complete) "complete" else "partial")
            put("rows", JsonArray(rows))
            put("diagnostics", JsonArray(diagnostics))
            putEvidence(source, matches, run.takeIf { retained })
            capture?.let { put("capture", it) }
        }
        archive?.append(result)
        verify?.invoke(result)
        val first = total++ == 0
        if (format == null) return
        fun emit() {
            for (issue in diagnostics) writeText("$issue\n", error = true)
            render(first, source, status, rows, result)
        }
        // A failed save must not leave a partial response or run diagnostics on either stream.
        if (archive == null) emit() else pending += ::emit
    }

    private fun render(first: Boolean, source: String, status: String, rows: List<JsonObject>, result: JsonObject) {
        when (format) {
            null -> Unit
            Format.JSON -> {
                writeText(if (first) """{"results":[""" else ",")
                writeText(result.toString())
            }
            Format.JSONL -> writeText("$result\n")
            Format.TABLE -> {
                if (first) writeText("Source\tStatus\tRow\tField\tValue\n")
                if (rows.isEmpty()) writeText("$source\t$status\t-\t-\t-\n")
                for ((index, row) in rows.withIndex()) {
                    if (row.isEmpty()) writeText("$source\t$status\t${index + 1}\t-\t-\n")
                    for ((key, value) in row) {
                        writeText("$source\t$status\t${index + 1}\t$key\t$value\n")
                    }
                }
            }
        }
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
        archive?.finish(run, summary)
        pending.forEach { it() }
        verify?.invoke(summary)
        when (format) {
            null -> Unit
            Format.JSON -> writeText("],\"summary\":$summary}\n")
            Format.JSONL -> writeText("$summary\n")
            Format.TABLE -> writeText("Total $total\tUnresolved $unresolved\tFailed $failed\tCoverage $coverage\tExit $exit\n")
        }
        return exit
    }
}

internal fun diagnostic(source: String, code: String, issue: Diagnostic? = null): JsonObject = buildJsonObject {
    put("diagnosticVersion", 1)
    put("phase", "run")
    put("code", code)
    put("source", source)
    issue?.row?.let { put("row", it) }
    issue?.field?.let { put("field", it) }
    issue?.matched?.let { put("matched", it) }
    put("retryable", false)
}
