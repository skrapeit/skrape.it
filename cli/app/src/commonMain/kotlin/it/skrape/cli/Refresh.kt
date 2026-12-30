package it.skrape.cli

import kotlinx.serialization.json.*
import kotlin.time.Clock
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlin.uuid.Uuid

internal const val MAX_REFRESH_SOURCES = 8
private const val DISPLAY_BYTES = 896
private const val DISPLAY_REFS = 4
private const val MAX_RECORD_BYTES = 1984

/** A null expected value checks for exactly one list item. Equality checks only apply to strings. */
internal data class Requirement(val source: String, val field: String, val value: String?) {
    fun matches(row: JsonObject?): Boolean = when {
        row == null -> false
        value != null -> row.text(field) == value
        else -> (row[field] as? JsonArray)?.size == 1
    }
}

internal fun requirements(expected: Requirement?, singles: List<String>): List<Requirement> {
    if (singles.size > MAX_REFRESH_SOURCES) throw InputFailure(InputError.INVALID_LIMIT)
    if (singles.distinct().size != singles.size) throw InputFailure(InputError.INVALID_INPUT)
    return listOfNotNull(expected) + singles.map { parseField(it, null) }
}

internal fun parseRequirement(argument: String): Requirement {
    if ('=' !in argument) throw InputFailure(InputError.INVALID_INPUT)
    return parseField(argument.substringBefore('='), argument.substringAfter('='))
}

private fun parseField(key: String, expected: String?): Requirement {
    if ('/' !in key) throw InputFailure(InputError.INVALID_INPUT)
    return Requirement(key.substringBefore('/'), key.substringAfter('/'), expected)
}

private class Observation(
    val record: JsonObject,
    val document: Document?,
    val bytes: Int,
    val readAt: String,
    val started: TimeMark,
    val requests: Int,
    val reason: String?,
) {
    val action = record.getValue("diagnostics").jsonArray.firstOrNull()?.jsonObject?.takeIf { "step" in it }
}

internal class RefreshResult(val json: JsonObject, val verified: VerifiedRun) {
    fun emit(format: Format): Int {
        val summary = json.getValue("summary").jsonObject
        if (format == Format.JSONL) {
            for (record in json.getValue("results").jsonArray) writeText("$record\n")
            writeText("$summary\n")
        } else writeText("$json\n")
        return summary.getValue("exit").jsonPrimitive.int
    }
}

/** One host-approved manifest per connection. Never resolve a recipe or a path from tool arguments. */
internal class Refresh(
    private val job: PreparedJob,
    grants: String?,
    network: Boolean,
    private val planned: PlannedJob? = null,
) {
    val id = job.id
    val sources = job.sources.map { it.id }
    private var localRenders = 0
    private var lastRun: String? = null
    private var lastChecks = emptyList<Requirement>()
    private var latest = emptyMap<String, Observation>()

    init {
        if (sources.size > MAX_REFRESH_SOURCES) throw InputFailure(InputError.INVALID_LIMIT)
        if (job.sources.map { it.file.lowercase() }.toSet().size != sources.size) {
            throw ReplayFailure("DUPLICATE_ID", "/sources")
        }
    }

    private val grant = RefreshGrant.load(job, grants, network)
    val online: Boolean get() = grant != null
    val localPlan: Boolean get() = planned != null

    fun execute(required: List<Requirement>, retry: String? = null, previous: String? = null): RefreshResult {
        if ((retry == null) != (previous == null)) throw InputFailure(InputError.INVALID_INPUT)
        if (retry != null && (previous != lastRun || retry !in latest || required != lastChecks)) {
            throw InputFailure(InputError.DENIED)
        }
        required.forEach(::validate)
        if (latest.any { (id, observation) ->
                (retry == null || retry == id) && observation.action != null
            }) throw InputFailure(InputError.DENIED)
        if (planned != null && ++localRenders > MAX_GRANT_CALLS) throw ReplayFailure("LIMIT_REACHED")
        grant?.reserve()
        val run = "r${Uuid.random()}"
        val next = job.sources.associate { source ->
            val observed = if (retry == null || retry == source.id) read(source, run) else latest.getValue(source.id)
            source.id to observed
        }
        val expired = grant?.let { permission ->
            next.filterValues { it.started.elapsedNow() >= permission.maxAge }.keys
        }.orEmpty()
        val results = next.map { (id, value) ->
            value.compact(
                id, required.filter { it.source == id },
                reused = retry != null && retry != id, expired = id in expired, online = online,
            )
        }
        val failed = results.count { it.text("status") == "failed" }
        val incomplete = results.any { it.text("status") != "ok" }
        val exit = when {
            failed == results.size -> 4
            incomplete -> 3
            else -> 0
        }
        val fetched = next.filterKeys { retry == null || it == retry }.values
        val response = buildJsonObject {
            put("results", JsonArray(results))
            putJsonObject("summary") {
                put("kind", "refresh")
                put("job", id)
                put("jobVersion", 1)
                put("run", run)
                put("readAttempts", fetched.size)
                put("decodedBytes", fetched.sumOf { it.bytes })
                put("requests", fetched.sumOf { it.requests })
                put("incomplete", incomplete)
                put("requirements", when {
                    required.isEmpty() -> "not_requested"
                    results.any { JsonPrimitive("REQUIREMENT_UNMET") in it.getValue("issues").jsonArray } -> "unmet"
                    incomplete -> "unverified"
                    else -> "met"
                })
                put("freshness", when {
                    expired.isNotEmpty() -> "expired"
                    !online || failed > 0 -> "unknown"
                    else -> "within_window"
                })
                put("exit", exit)
            }
        }
        if (response.toString().encodeToByteArray().size > MCP_RESULT_BYTES - 64) {
            throw ReplayFailure("INVALID_LIMIT")
        }
        latest = next
        lastRun = run
        lastChecks = required
        return RefreshResult(response, VerifiedRun(run, next.values.mapNotNull { it.document }))
    }

    fun explainFailure(run: String, source: String): JsonObject? {
        if (run != lastRun) return null
        val observation = latest[source] ?: return null
        if (observation.document != null || (!online && !localPlan)) return null
        return buildJsonObject {
            put("run", run)
            put("source", source)
            put("evidence", JsonArray(emptyList()))
            put("diagnostics", observation.record.getValue("diagnostics"))
            observation.reason?.let { put("reason", it) }
        }
    }

    private fun validate(required: Requirement) {
        val source = job.sources.singleOrNull { it.id == required.source } ?: throw InputFailure(InputError.DENIED)
        val rule = job.recipe(source)
        val valid = when (val value = required.value) {
            null -> rule.declaresList(required.field)
            else -> rule.requiresString(required.field) && value.isNotEmpty() && value.codePointCount() <= 128
        }
        if (!valid) throw InputFailure(InputError.INVALID_INPUT)
    }

    private fun read(source: Job.Source, run: String): Observation {
        val rule = job.recipe(source)
        val records = mutableListOf<JsonObject>()
        val report = Report(null, run = run) { records += it }
        val started = TimeSource.Monotonic.markNow()
        val page = try {
            when {
                grant != null -> grant.read(source.id)
                planned != null -> planned.render(job.read(source))
                else -> Snapshot(job.read(source), null)
            }
        } catch (failure: InputFailure) {
            Snapshot(error = failure.acquisitionCode)
        }
        val observed = Clock.System.now().toString()
        val document = page.html?.let { Document(source.id, rule, it, page.base) }
        if (document == null) report.failure(source.id, rule, page.error, snapshot = page)
        else report.evaluate(document)
        report.finish()
        val count = page.capture?.get("requests")?.jsonPrimitive?.int ?: 0
        val reason = page.capture?.text("reason") ?: "DENIED".takeIf { online && page.capture == null }
        return Observation(records.first(), document, page.html?.encodeToByteArray()?.size ?: 0, observed, started, count, reason)
    }
}

private fun Observation.compact(source: String, required: List<Requirement>, reused: Boolean, expired: Boolean, online: Boolean): JsonObject {
    val rows = record.getValue("rows").jsonArray
    val checked = !expired && record.text("status") == "ok"
    val matches = !checked || required.all { it.matches(rows.singleOrNull()?.jsonObject) }
    val fits = rows.toString().encodeToByteArray().size <= DISPLAY_BYTES
    val status = when {
        record.text("status") == "failed" -> "failed"
        expired || !fits || !matches || record.text("status") != "ok" -> "needs_review"
        else -> "ok"
    }
    val refs = record.getValue("evidence").jsonArray
    val diagnostics = record.getValue("diagnostics").jsonArray
    val referenceLimit = if (online) PAGE_SIZE else DISPLAY_REFS
    fun render(includeRefs: Boolean) = buildJsonObject {
        put("source", source)
        put("status", status)
        put("readAt", readAt)
        put("reused", reused)
        put("rows", if (fits) rows else JsonArray(emptyList()))
        put("rowsOmitted", !fits)
        put("coverage", record.getValue("coverage"))
        action?.let { put("actionFailure", it) }
        reason?.let { put("reason", it) }
        put("recovery", when {
            action != null || reason in setOf("ROBOTS", "REDIRECT", "DENIED", "CONTENT_TYPE", "LIMIT_REACHED") -> "CHECK_SOURCE"
            expired || (online && status == "failed") -> "REFRESH_SOURCE"
            status == "failed" -> "REPLACE_INPUT"
            !fits -> "NARROW_PROJECTION"
            status == "needs_review" -> "CHECK_SOURCE"
            else -> "NONE"
        })
        putJsonArray("issues") {
            if (expired) add("STALE_INPUT")
            if (!fits) add("OUTPUT_LIMIT")
            if (!matches) add("REQUIREMENT_UNMET")
            diagnostics.take(DISPLAY_REFS).forEach { add(it.jsonObject.getValue("code")) }
        }
        put("issuesTruncated", diagnostics.size > DISPLAY_REFS)
        putJsonArray("evidence") {
            if (includeRefs) refs.take(referenceLimit).forEach { add(it.jsonObject.getValue("id")) }
        }
        put("evidenceTruncated", (!includeRefs && refs.isNotEmpty()) || refs.size > referenceLimit ||
            record.getValue("evidenceTruncated").jsonPrimitive.boolean)
    }
    val recordWithRefs = render(true)
    return if (recordWithRefs.toString().encodeToByteArray().size <= MAX_RECORD_BYTES) recordWithRefs else render(false)
}
