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
    private val localPlan by value("--plan", help = "Repeat the approved local DOM plan from the baseline")
    private val parameters by option("--param", help = "Bind a public plan parameter as key=value").transformAll { it }
    private val against by value("--against", help = "Saved run to check against")
    private val inputs by value("--inputs", help = "Approve originals for the baseline")
    override fun help(context: Context) = "Check local fixtures against a verified baseline. Changes fail the test."

    override fun compare(identity: String): Int = withPreparedJob(job) { prepared ->
        val before = restore(against ?: return@withPreparedJob preflight("MISSING_PARAMETER"), inputs)
        val planned = prepared.bindPlan(localPlan, parameters)
        if (planned != null || before.pages.any { it.proof != null }) {
            val original = before.pages.singleOrNull()
            if (planned == null || original?.proof?.plan != planned.actions.definition ||
                original.base != null || original.capture != null || original.id != prepared.sources.single().id
            ) return@withPreparedJob preflight("DENIED")
        }
        val problems = mutableMapOf<String, String>()
        val bases = before.pages.associate { it.id to it.base }
        val current = prepared.sources.map { source ->
            val html = try {
                prepared.read(source)
            } catch (error: InputFailure) {
                problems[source.id] = if (error.reason == InputError.INPUT_MISSING) "INPUT_MISSING" else error.acquisitionCode
                null
            }
            val base = if (planned == null) bases[source.id] else null
            val rule = prepared.recipe(source)
            if (planned == null || html == null) Document(source.id, rule, html, base)
            else {
                val snapshot = planned.render(html)
                if (snapshot.html == null) problems[source.id] = snapshot.error
                Document(source.id, rule, snapshot.html, snapshot.base)
            }
        }
        differences(identity, before.pages, current, failChanges = true, problems = problems)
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

private fun differences(
    identity: String,
    before: List<Document>,
    after: List<Document>,
    failChanges: Boolean,
    problems: Map<String, String> = emptyMap(),
): Int {
    val old = before.associateBy { it.id }
    val new = after.associateBy { it.id }
    var unresolved = 0
    var changes = 0
    val entries = buildJsonArray {
        for (source in old.keys + new.keys) {
            val result = compareSource(source, identity, old[source], new[source], problems[source])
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

private fun compareSource(
    source: String,
    key: String,
    before: Document?,
    after: Document?,
    error: String?,
): JsonObject = buildJsonObject {
    put("source", source)
    val old = before?.takeIf { it.html != null }?.evaluation
    val new = after?.takeIf { it.html != null }?.evaluation
    fun unresolved(reason: String) {
        put("status", "unresolved")
        put("reason", reason)
        references("old", source, old)
        references("new", source, new)
    }
    if (before == null || after == null || old == null || new == null) {
        unresolved(error ?: "INPUT_MISSING")
        return@buildJsonObject
    }
    val ruleChanged = readDefinition(before.rule.definition) != readDefinition(after.rule.definition)
    val inputChanged = before.html != after.html || before.base != after.base
    val control = when {
        ruleChanged && inputChanged -> "mixed"
        ruleChanged -> "rule"
        inputChanged -> "input"
        else -> "unchanged"
    }
    put("control", control)
    val problem = when {
        control == "mixed" -> "INCONCLUSIVE"
        !old.complete || !new.complete -> "LIMIT_REACHED"
        !before.rule.declaresScalar(key) || !after.rule.declaresScalar(key) -> "MISSING_KEY"
        else -> old.identityError(key) ?: new.identityError(key)
            ?: (old.diagnostics + new.diagnostics).firstOrNull { it.row == null }?.code?.name
    }
    if (problem != null) {
        unresolved(problem)
        return@buildJsonObject
    }
    val changes = mutableListOf<JsonObject>()
    val uncertain = mutableListOf<JsonObject>()
    for ((id, left, right, kind) in compareRows(key, old.rows, new.rows)) {
        val leftRow = left?.index?.plus(1)
        val rightRow = right?.index?.plus(1)
        val failure = old.diagnostics.find { it.row == leftRow } ?: new.diagnostics.find { it.row == rightRow }
        if (failure == null && kind == null) continue
        val row = buildJsonObject {
            put("identity", id)
            put("kind", if (failure != null) "unresolved" else kind?.wire)
            if (failure != null) put("reason", failure.code.name)
            put("old", left?.value ?: JsonNull)
            put("new", right?.value ?: JsonNull)
            references("old", source, old.takeIf { left != null }, leftRow)
            references("new", source, new.takeIf { right != null }, rightRow)
        }
        if (failure == null) changes += row else uncertain += row
    }
    put("changes", JsonArray(changes))
    put("unresolvedRows", JsonArray(uncertain))
    if (uncertain.isNotEmpty()) {
        put("status", "unresolved")
        put("reason", "UNRESOLVED_ROWS")
    } else {
        put("status", if (changes.isEmpty()) "unchanged" else "changed")
    }
}

internal enum class RowChange(val wire: String) { ADDED("added"), REMOVED("removed"), CHANGED("changed") }

internal data class RowComparison(
    val identity: JsonElement,
    val left: IndexedValue<JsonObject>?,
    val right: IndexedValue<JsonObject>?,
    val kind: RowChange?,
)

/** Call only after resolving ambiguous and duplicate identities on each side. */
internal fun compareRows(key: String, old: List<JsonObject>, new: List<JsonObject>): List<RowComparison> {
    val prior = old.withIndex().associateBy { it.value.getValue(key) }
    val next = new.withIndex().associateBy { it.value.getValue(key) }
    return (prior.keys + next.keys).map { id ->
        val left = prior[id]
        val right = next[id]
        val kind = when {
            left == null -> RowChange.ADDED
            right == null -> RowChange.REMOVED
            left.value == right.value -> null
            else -> RowChange.CHANGED
        }
        RowComparison(id, left, right, kind)
    }
}

internal fun JsonObject.rowIdentity(key: String): JsonPrimitive? =
    (get(key) as? JsonPrimitive)?.takeUnless { it == JsonNull || it.content.isBlank() }

private fun Evaluation.identityError(key: String): String? {
    val seen = mutableSetOf<JsonPrimitive>()
    for (row in rows) {
        val value = row.rowIdentity(key) ?: return "MISSING_KEY"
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
                add(group.reference(source, candidate))
            }
        }
    }
}
