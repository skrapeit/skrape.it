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

internal class Document(
    val id: String,
    val rule: Recipe,
    val html: String?,
    val base: String?,
    val capture: JsonObject? = null,
) {
    val evaluation by lazy { rule.evaluate(checkNotNull(html), base) }

    fun metadata(retention: String): JsonObject = buildJsonObject {
        put("source", id)
        put("recipeVersion", 1)
        put("recipeSha256", rule.definition.digest())
        put("inputSha256", html?.digest())
        put("baseUrl", base)
        put("retention", retention)
        for (key in listOf("requestedUrl", "finalUrl", "capturedAt", "rendererVersion", "region")) {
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
internal class Archive(private val path: String, private val snapshots: Boolean) {
    var job: String? = null
    private val documents = mutableListOf<Document>()
    private val stream = StringBuilder()
    private var remaining = RESULT_BYTES

    fun add(document: Document) {
        if (document.rule.definition.encodeToByteArray().size > DEFINITION_BYTES) throw InputFailure(InputError.INVALID_LIMIT)
        documents += document
    }

    fun append(record: JsonObject) {
        val line = "$record\n"
        remaining -= line.encodeToByteArray().size
        if (remaining < 0) throw InputFailure(InputError.INVALID_LIMIT)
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
                        page.html == null -> "missing"
                        snapshots -> "snapshot"
                        else -> "reference"
                    }
                    add(page.metadata(retention))
                }
            }
        }.toString()
        if (manifest.encodeToByteArray().size > DEFINITION_BYTES) throw InputFailure(InputError.INVALID_LIMIT)
        directory(path, create = true) { files ->
            files.write("job.json", definition)
            files.write("results.jsonl", results)
            documents.forEachIndexed { index, page ->
                files.write("recipe-$index.json", page.rule.definition)
                if (snapshots && page.html != null) files.write("page-$index.html", page.html)
            }
            files.write("manifest.json", manifest)
        }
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
