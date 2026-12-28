package it.skrape.cli

import kotlinx.serialization.json.*
import okio.ByteString.Companion.encodeUtf8

internal const val RESULT_BYTES = 8 * 1024 * 1024
internal interface RunFiles {
    fun read(name: String, limit: Int): String
    fun write(name: String, value: String)
}

internal expect fun <T> directory(path: String, create: Boolean = false, block: (RunFiles) -> T): T

internal fun String.digest(): String = encodeUtf8().sha256().hex()

internal fun String.safeBase(): Boolean =
    length <= MAX_BASE_UNITS && (startsWith("https://") || startsWith("http://")) &&
        isHttpUrl() && none { it in "?#;" }

internal enum class Retention(val wire: String) {
    SNAPSHOT("snapshot"), REFERENCE("reference"), REDACTED("redacted"), MISSING("missing")
}

internal class Document(
    val id: String,
    val rule: Recipe,
    val html: String?,
    val base: String?,
    val capture: JsonObject? = null,
    val renderer: String? = null,
    val proof: ActionProof? = null,
) {
    val evaluation by lazy { rule.evaluate(checkNotNull(html), base) }

    fun metadata(retention: Retention): JsonObject = buildJsonObject {
        put("source", id)
        put("recipeVersion", 1)
        put("recipeSha256", rule.definition.digest())
        put("inputSha256", html?.digest())
        put("baseUrl", base)
        put("retention", retention.wire)
        put("rendererVersion", renderer)
        proof?.let {
            put("planVersion", 1)
            put("planSha256", it.plan.digest())
            put("checkpointsSha256", it.checkpoints.digest())
        }
        for (key in listOf("requestedUrl", "finalUrl", "capturedAt", "region")) {
            put(key, capture?.get(key) ?: JsonNull)
        }
        capture?.let { put("capture", it) }
    }
}

internal fun settings(): JsonObject = buildJsonObject {
    put("savedRunVersion", 1)
    put("jobVersion", 1)
    put("resultVersion", 1)
    put("cliVersion", CLI_VERSION)
    put("libraryVersion", parserVersion)
    put("parserVersion", parserVersion)
    put("evaluatorVersion", "projection-v1")
    put("encoding", "UTF-8")
    put("locale", "und")
    put("normalization", "parser-text-v1")
    putJsonObject("limits") {
        put("inputBytes", DOCUMENT_BYTES)
        put("resultBytes", RESULT_BYTES)
        for (key in listOf("rows", "matchesPerField")) put(key, evaluationLimits().getValue(key))
    }
}

// Save only at the caller's request. The manifest is the commit marker and is always written last.
internal class Archive(
    private val files: RunFiles,
    private val snapshots: Boolean,
    private val job: String?,
) {
    private val documents = mutableListOf<Document>()
    private val stream = StringBuilder()
    private var remaining = RESULT_BYTES

    fun add(document: Document) {
        if (document.rule.definition.encodeToByteArray().size > DEFINITION_BYTES) throw OutputFailure()
        documents += document
    }

    fun append(record: JsonObject) {
        val line = "$record\n"
        remaining -= line.encodeToByteArray().size
        if (remaining < 0) throw OutputFailure()
        stream.append(line)
    }

    fun finish(run: String, summary: JsonObject) {
        append(summary)
        val definition = job ?: singleSourceJob(documents.single().id)
        val results = stream.toString()
        val manifest = buildJsonObject {
            settings().forEach { (key, value) -> put(key, value) }
            put("run", run)
            put("jobSha256", definition.digest())
            put("resultSha256", results.digest())
            putJsonArray("sources") {
                for (page in documents) {
                    val retention = when {
                        page.html == null -> Retention.MISSING
                        snapshots -> Retention.SNAPSHOT
                        else -> Retention.REFERENCE
                    }
                    add(page.metadata(retention))
                }
            }
        }.toString()
        if (manifest.encodeToByteArray().size > DEFINITION_BYTES) throw OutputFailure()
        files.write("job.json", definition)
        files.write("results.jsonl", results)
        documents.forEachIndexed { index, page ->
            files.write("recipe-$index.json", page.rule.definition)
            page.proof?.let {
                files.write("plan-$index.json", it.plan)
                files.write("checkpoints-$index.json", it.checkpoints)
            }
            if (snapshots && page.html != null) files.write("page-$index.html", page.html)
        }
        files.write("manifest.json", manifest)
    }
}

// The original command path never becomes an implicit permission to read that path later.
private fun singleSourceJob(id: String): String = buildJsonObject {
    put("jobVersion", 1)
    put("id", "extract")
    putJsonArray("sources") {
        addJsonObject {
            put("id", id)
            put("file", "input.html")
            put("recipe", "recipe-0.json")
        }
    }
}.toString()
