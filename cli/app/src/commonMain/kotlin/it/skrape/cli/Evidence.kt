package it.skrape.cli

import com.github.ajalt.clikt.core.*
import com.github.ajalt.clikt.parameters.arguments.argument
import kotlinx.serialization.json.*

internal const val PAGE_SIZE = 16

internal fun MatchGroup.reference(source: String, candidate: Int) = "$source/$row/$field/$candidate"

internal fun JsonObjectBuilder.putEvidence(source: String, groups: List<MatchGroup>, run: String?, offset: Int = 0) {
    var skip = offset
    var emitted = 0
    putJsonArray("evidence") {
        for (group in groups) {
            if (skip >= group.count) {
                skip -= group.count
                continue
            }
            for (candidate in skip + 1..group.count) {
                if (emitted == PAGE_SIZE) break
                addJsonObject {
                    put("evidenceVersion", 1)
                    put("id", group.reference(source, candidate))
                    put("rule", group.rule)
                    put("locator", "row[${group.row}]/${group.field}[$candidate]")
                    put("matched", group.count)
                    put("conversion", group.conversion)
                    put("redacted", true)
                }
                emitted++
            }
            if (emitted == PAGE_SIZE) break
            skip = 0
        }
    }
    val next = offset + emitted
    val more = next < groups.sumOf { it.count }
    put("evidenceTruncated", more)
    if (more && run != null) put("continuation", cursor(run, source, next))
    if (more && run == null) put("continuationUnavailable", "RUN_NOT_SAVED")
}

private fun cursor(run: String, source: String, offset: Int) =
    "e${("$run/$source/$offset").digest().take(32)}.$offset"

internal class Explain : CoreCliktCommand("explain") {
    private val saved by argument("DIRECTORY")
    private val source by value("--source", help = "Choose one source from a saved job")
    private val inputs by value("--inputs", help = "Approve an original input directory")
    private val continuation by value("--continuation", help = "Read the next page of field references")

    override fun help(context: Context) = "Verify a saved run and explain its field matches without page contents."

    override fun run() {
        val replay = restore(saved, inputs)
        val page = replay.pages.singleOrNull { source == null || it.id == source }
            ?: throw InputFailure(InputError.INVALID_INPUT)
        val offset = continuation?.let { token ->
            val index = token.substringAfterLast('.').toIntOrNull()
            if (index == null || index <= 0 || index % PAGE_SIZE != 0 ||
                index >= page.evaluation.evidence.sumOf { it.count } ||
                token != cursor(replay.run, page.id, index)) throw InputFailure(InputError.INVALID_INPUT)
            index
        } ?: 0
        val explanation = buildJsonObject {
            put("run", replay.run)
            put("source", page.id)
            put("inputSha256", page.html?.digest())
            put("recipeSha256", page.rule.definition.digest())
            putEvidence(page.id, page.evaluation.evidence, replay.run, offset)
            putJsonArray("diagnostics") {
                page.evaluation.diagnostics.forEach { issue ->
                    add(diagnostic(page.id, issue.code.name, issue))
                }
            }
        }
        writeText("$explanation\n")
    }
}
