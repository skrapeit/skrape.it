package it.skrape.cli

import com.github.ajalt.clikt.core.*
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.options.*
import kotlinx.serialization.json.*

internal class Validate(private val root: Skrape) : CoreCliktCommand("validate") {
    private val job by argument("JOB")
    private val json by option("--json", help = "Emit JSON (default)").flag()
    override fun help(context: Context) = "Compile all job recipes without opening an input page."

    override fun run() {
        root.exit = withPreparedJob(job) { prepared ->
            writeText("""{"valid":true,"jobVersion":1,"sources":${prepared.sources.size}}""" + "\n")
            0
        }
    }
}

internal abstract class Comparison(name: String, private val root: Skrape) : CoreCliktCommand(name) {
    private val key by value("--key", help = "Required scalar row identity in each source")
    private val json by option("--json", help = "Emit JSON (default)").flag()

    final override fun run() {
        val identity = key
        root.exit = when {
            identity == null -> preflight("MISSING_PARAMETER")
            !Job.validId(identity) -> preflight("INVALID_INPUT")
            else -> compare(identity)
        }
    }

    protected abstract fun compare(identity: String): Int
}

internal class TestJob(root: Skrape) : Comparison("test", root) {
    private val job by argument("JOB")
    private val against by value("--against", help = "Saved run to check against")
    private val inputs by value("--inputs", help = "Approve originals for the baseline")
    override fun help(context: Context) = "Check local fixtures against a verified baseline. Changes fail the test."

    override fun compare(identity: String): Int = withPreparedJob(job) { prepared ->
        val before = restore(against ?: return@withPreparedJob preflight("MISSING_PARAMETER"), inputs)
        val bases = before.pages.associate { it.id to it.base }
        val current = prepared.sources.map { source ->
            val html = try {
                prepared.read(source)
            } catch (_: InputFailure) {
                null
            }
            Document(source.id, prepared.recipe(source), html, bases[source.id])
        }
        differences(identity, before.pages, current, failChanges = true)
    }
}

internal class Diff(root: Skrape) : Comparison("diff", root) {
    private val first by argument("OLD")
    private val second by argument("NEW")
    private val oldInputs by value("--old-inputs", help = "Approve originals for OLD")
    private val newInputs by value("--new-inputs", help = "Approve originals for NEW")
    override fun help(context: Context) = "Compare two verified runs by source ID and row identity."

    override fun compare(identity: String): Int {
        val old = restore(first, oldInputs)
        val new = restore(second, newInputs)
        return differences(identity, old.pages, new.pages, failChanges = false)
    }
}

private fun differences(identity: String, before: List<Document>, after: List<Document>, failChanges: Boolean): Int {
    val old = before.associateBy { it.id }
    val new = after.associateBy { it.id }
    var unresolved = 0
    var changes = 0
    val entries = buildJsonArray {
        for (source in old.keys + new.keys) {
            val result = compareSource(source, identity, old[source], new[source])
            if ("reason" in result) unresolved++
            changes += (result["changes"] as? JsonArray)?.size ?: 0
            add(result)
        }
    }
    val exit = if (unresolved > 0 || (failChanges && changes > 0)) 3 else 0
    val report = buildJsonObject {
        put("comparisonVersion", 1)
        put("key", identity)
        put("sources", entries)
        put("changes", changes)
        put("unresolved", unresolved)
        put("exit", exit)
    }
    writeText("$report\n")
    return exit
}

private fun compareSource(source: String, key: String, a: Document?, b: Document?): JsonObject = buildJsonObject {
    put("source", source)
    fun unresolved(reason: String) {
        put("status", "unresolved")
        put("reason", reason)
    }
    if (a == null || b == null || a.html == null || b.html == null) {
        unresolved("INPUT_MISSING")
        return@buildJsonObject
    }
    val ruleChanged = readDefinition(a.rule.definition) != readDefinition(b.rule.definition)
    val inputChanged = a.html != b.html || a.base != b.base
    val control = when {
        ruleChanged && inputChanged -> "mixed"
        ruleChanged -> "rule"
        inputChanged -> "input"
        else -> "unchanged"
    }
    put("control", control)
    val old = a.evaluation
    val new = b.evaluation
    val problem = when {
        control == "mixed" -> "INCONCLUSIVE"
        !old.complete || !new.complete -> "INCOMPLETE_INPUT"
        else -> old.identityError(key) ?: new.identityError(key)
            ?: (old.diagnostics.firstOrNull() ?: new.diagnostics.firstOrNull())?.code?.name
    }
    if (problem != null) {
        unresolved(problem)
        references("old", source, old)
        references("new", source, new)
        return@buildJsonObject
    }
    val changes = rowChanges(source, key, old, new)
    put("status", if (changes.isEmpty()) "unchanged" else "changed")
    put("changes", changes)
}

private fun rowChanges(source: String, key: String, old: Evaluation, new: Evaluation): JsonArray = buildJsonArray {
    val prior = old.rows.withIndex().associateBy { it.value.getValue(key) }
    val next = new.rows.withIndex().associateBy { it.value.getValue(key) }
    for (id in prior.keys + next.keys) {
        val left = prior[id]
        val right = next[id]
        if (left?.value == right?.value) continue
        addJsonObject {
            put("identity", id)
            put("kind", when {
                left == null -> "added"
                right == null -> "removed"
                else -> "changed"
            })
            put("old", left?.value ?: JsonNull)
            put("new", right?.value ?: JsonNull)
            references("old", source, old.takeIf { left != null }, left?.index?.plus(1))
            references("new", source, new.takeIf { right != null }, right?.index?.plus(1))
        }
    }
}

private fun Evaluation.identityError(key: String): String? {
    val seen = mutableSetOf<JsonPrimitive>()
    for (row in rows) {
        val value = row[key] as? JsonPrimitive
        if (value == null || value == JsonNull || value.content.isBlank()) return "MISSING_KEY"
        if (!seen.add(value)) return "DUPLICATE_KEY"
    }
    return null
}

private fun JsonObjectBuilder.references(prefix: String, source: String, record: Evaluation?, row: Int? = null) {
    val matches = record?.evidence.orEmpty().filter { row == null || it.row == row }
    put("${prefix}EvidenceTruncated", matches.sumOf { it.count } > PAGE_SIZE)
    putJsonArray("${prefix}Evidence") {
        var emitted = 0
        for (group in matches) {
            for (candidate in 1..group.count) {
                if (emitted++ >= PAGE_SIZE) return@putJsonArray
                add("$source/${group.row}/${group.field}/$candidate")
            }
        }
    }
}
