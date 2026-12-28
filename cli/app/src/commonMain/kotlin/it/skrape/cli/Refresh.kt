package it.skrape.cli

import kotlinx.serialization.json.*
import kotlin.time.Clock
import kotlin.uuid.Uuid

internal const val MAX_REFRESH_SOURCES = 8
private const val DISPLAY_BYTES = 896
private const val DISPLAY_REFS = 4
private const val MAX_RECORD_BYTES = 1984

internal data class Requirement(val source: String, val field: String, val value: String)

internal fun parseRequirement(argument: String): Requirement {
    val key = argument.substringBefore('=')
    if ('/' !in key || '=' !in argument) throw InputFailure(InputError.INVALID_INPUT)
    return Requirement(key.substringBefore('/'), key.substringAfter('/'), argument.substringAfter('='))
}

private class Observation(
    val record: JsonObject,
    val document: Document?,
    val bytes: Int,
    val readAt: String,
)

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
internal class Refresh(private val job: PreparedJob) {
    val id = job.id
    val sources = job.sources.map { it.id }
    private var lastRun: String? = null
    private var lastRequirement: Requirement? = null
    private var latest = emptyMap<String, Observation>()

    init {
        if (sources.size > MAX_REFRESH_SOURCES) throw InputFailure(InputError.INVALID_LIMIT)
        if (job.sources.map { it.file.lowercase() }.toSet().size != sources.size) {
            throw ReplayFailure("DUPLICATE_ID", "/sources")
        }
    }

    fun execute(required: Requirement?, retry: String? = null, previous: String? = null): RefreshResult {
        if ((retry == null) != (previous == null)) throw InputFailure(InputError.INVALID_INPUT)
        if (retry != null && (previous != lastRun || retry !in latest || required != lastRequirement)) {
            throw InputFailure(InputError.DENIED)
        }
        if (required != null) validate(required)
        val run = "r${Uuid.random()}"
        val next = job.sources.associate { source ->
            val observed = if (retry == null || retry == source.id) read(source, run) else latest.getValue(source.id)
            source.id to observed
        }
        val results = next.map { (id, value) ->
            value.compact(id, required?.takeIf { it.source == id }, retry != null && retry != id)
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
                put("requests", 0)
                put("incomplete", incomplete)
                put("freshness", "unknown")
                put("exit", exit)
            }
        }
        if (response.toString().encodeToByteArray().size > MCP_RESULT_BYTES - 64) {
            throw ReplayFailure("INVALID_LIMIT")
        }
        latest = next
        lastRun = run
        lastRequirement = required
        return RefreshResult(response, VerifiedRun(run, next.values.mapNotNull { it.document }))
    }

    private fun validate(required: Requirement) {
        val source = job.sources.singleOrNull { it.id == required.source } ?: throw InputFailure(InputError.DENIED)
        val fields = readDefinition(job.recipe(source).definition).getValue("fields").jsonArray
        val field = fields.singleOrNull { it.jsonObject.text("key") == required.field }?.jsonObject
        if (field == null || field.text("expect") != "one" || (field.text("type") ?: "string") != "string" ||
            required.value.isEmpty() || required.value.length > 128) {
            throw InputFailure(InputError.INVALID_INPUT)
        }
    }

    private fun read(source: Job.Source, run: String): Observation {
        val rule = job.recipe(source)
        val records = mutableListOf<JsonObject>()
        val report = Report(null, run = run) { records += it }
        val document = try {
            Document(source.id, rule, job.read(source), null)
        } catch (failure: InputFailure) {
            val code = if (failure.reason == InputError.INVALID_LIMIT) "LIMIT_REACHED" else "ACQUISITION_FAILED"
            report.failure(source.id, rule, code)
            null
        }
        val observed = Clock.System.now().toString()
        document?.let(report::evaluate)
        report.finish()
        return Observation(records.first(), document, document?.html?.encodeToByteArray()?.size ?: 0, observed)
    }
}

private fun Observation.compact(source: String, required: Requirement?, reused: Boolean): JsonObject {
    val rows = record.getValue("rows").jsonArray
    val matches = required == null || rows.singleOrNull()?.jsonObject?.text(required.field) == required.value
    val fits = rows.toString().encodeToByteArray().size <= DISPLAY_BYTES
    val status = when {
        record.text("status") == "failed" -> "failed"
        !fits || !matches || record.text("status") != "ok" -> "needs_review"
        else -> "ok"
    }
    val refs = record.getValue("evidence").jsonArray
    val diagnostics = record.getValue("diagnostics").jsonArray
    fun render(includeRefs: Boolean) = buildJsonObject {
        put("source", source)
        put("status", status)
        put("readAt", readAt)
        put("reused", reused)
        put("rows", if (fits) rows else JsonArray(emptyList()))
        put("rowsOmitted", !fits)
        put("coverage", record.getValue("coverage"))
        put("recovery", when {
            status == "failed" -> "REPLACE_INPUT"
            !fits -> "NARROW_PROJECTION"
            status == "needs_review" -> "CHECK_SOURCE"
            else -> "NONE"
        })
        putJsonArray("issues") {
            if (!fits) add("OUTPUT_LIMIT")
            if (!matches) add("REQUIREMENT_UNMET")
            diagnostics.take(DISPLAY_REFS).forEach { add(it.jsonObject.getValue("code")) }
        }
        put("issuesTruncated", diagnostics.size > DISPLAY_REFS)
        putJsonArray("evidence") {
            if (includeRefs) refs.take(DISPLAY_REFS).forEach { add(it.jsonObject.getValue("id")) }
        }
        put("evidenceTruncated", (!includeRefs && refs.isNotEmpty()) || refs.size > DISPLAY_REFS ||
            record.getValue("evidenceTruncated").jsonPrimitive.boolean)
    }
    val recordWithRefs = render(true)
    return if (recordWithRefs.toString().encodeToByteArray().size <= MAX_RECORD_BYTES) recordWithRefs else render(false)
}
