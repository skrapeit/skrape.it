package it.skrape.cli

import com.github.ajalt.clikt.core.*
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.options.*
import kotlinx.serialization.json.*
import kotlin.time.Instant

internal class ReplayFailure(val code: String, val pointer: String = "", val source: String? = null) : Exception()
internal class VerifiedRun(val run: String, val pages: List<Document>)

internal class Replay(private val root: Skrape) : CoreCliktCommand("replay") {
    private val saved by argument("DIRECTORY")
    private val offline by option("--offline", help = "Always enforced").flag()
    private val check by option("--check", help = "Check availability without returning rows").flag()
    private val inputs by value("--inputs", help = "Approve an original input directory")
    private val recipe by value("--recipe", help = "Evaluate another rule on the verified input")
    private val lines by option("--jsonl").flag()

    override fun help(context: Context) = "Verify and re-evaluate saved pages offline. No actions or refresh."

    override fun run() {
        if (check && (recipe != null || lines)) throw InputFailure(InputError.INVALID_INPUT)
        val verified = restore(saved, inputs)
        if (check) {
            writeText("""{"replayable":true,"sources":${verified.pages.size}}""" + "\n")
            return
        }
        val replacement = recipe?.let { Recipe.parse(readFile(it, DEFINITION_BYTES)) }
        val format = if (lines) Format.JSONL else Format.JSON
        val report = if (replacement == null) Report(format, run = verified.run, retained = true) else Report(format)
        for (page in verified.pages) {
            report.evaluate(if (replacement == null) page else Document(page.id, replacement, page.html, page.base, page.capture, page.renderer))
        }
        root.exit = report.finish()
    }
}

private fun incompatible(pointer: String = ""): Nothing = throw ReplayFailure("INCOMPATIBLE_REPLAY", pointer)
private fun changed(pointer: String = ""): Nothing = throw ReplayFailure("INPUT_CHANGED", pointer)

private fun JsonObject.string(key: String): String =
    (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content ?: incompatible("/$key")

private fun RunFiles.checked(name: String, size: Int, expected: JsonElement?): String {
    val value = try {
        read(name, size)
    } catch (error: InputFailure) {
        if (error.reason == InputError.INPUT_MISSING) throw ReplayFailure("INPUT_MISSING", "/$name")
        if (error.reason == InputError.DENIED) throw error
        changed("/$name")
    }
    if (expected != JsonPrimitive(value.digest())) changed("/$name")
    return value
}

internal fun restore(saved: String, inputs: String?): VerifiedRun = directory(saved) { files ->
    val manifest = try {
        readDefinition(files.read("manifest.json", DEFINITION_BYTES))
    } catch (failure: InputFailure) {
        when (failure.reason) {
            InputError.INPUT_MISSING -> throw ReplayFailure("INPUT_MISSING", "/manifest.json")
            InputError.DENIED -> throw failure
            else -> changed("/manifest.json")
        }
    } catch (_: DefinitionException) {
        changed("/manifest.json")
    }
    val settings = settings()
    for ((key, expected) in settings) if (manifest[key] != expected) incompatible("/$key")
    if (manifest.keys != settings.keys + setOf("run", "jobSha256", "resultSha256", "sources")) incompatible()
    val run = manifest.string("run").takeIf(Job::validId) ?: incompatible("/run")
    val job = Job.parse(files.checked("job.json", DEFINITION_BYTES, manifest["jobSha256"]))
    val sources = manifest["sources"] as? JsonArray ?: incompatible("/sources")
    if (job.sources.size != sources.size) incompatible("/sources")
    val results = files.checked("results.jsonl", RESULT_BYTES, manifest["resultSha256"])

    fun load(approved: RunFiles?): List<Document> = job.sources.mapIndexed { index, source ->
        val entry = sources[index] as? JsonObject ?: incompatible("/sources/$index")
        try {
            loadPage(index, source, entry, files, approved)
        } catch (failure: ReplayFailure) {
            throw ReplayFailure(failure.code, "/sources/$index" + failure.pointer, source.id)
        }
    }
    val pages = if (inputs != null) directory(inputs, block = ::load) else load(null)
    // Check the stream digest above, then compare the authoritative observations structurally.
    var offset = 0
    val verifier = Report(null, run = run, retained = true) { actual ->
        val end = results.indexOf('\n', offset)
        if (end < 0) changed("/results.jsonl")
        val expected = try {
            readRecord(results.substring(offset, end))
        } catch (_: DefinitionException) {
            changed("/results.jsonl")
        }
        if (expected["run"] != JsonPrimitive(run) || expected.observations() != actual.observations()) {
            changed("/results.jsonl")
        }
        offset = end + 1
    }
    pages.forEach(verifier::evaluate)
    verifier.finish()
    if (offset != results.length) changed("/results.jsonl")
    VerifiedRun(run, pages)
}

private fun JsonObject.observations(): Map<String, JsonElement> {
    val result = (this - "continuation").toMutableMap()
    val capture = this["capture"] as? JsonObject
    if (capture != null) result["capture"] = JsonObject(capture - "capturedAt")
    return result
}

private fun loadPage(
    index: Int,
    source: Job.Source,
    entry: JsonObject,
    files: RunFiles,
    approved: RunFiles?,
): Document {
    if (entry["source"] != JsonPrimitive(source.id) || entry["recipeVersion"] != JsonPrimitive(1)) incompatible()
    val rule = Recipe.parse(files.checked("recipe-$index.json", DEFINITION_BYTES, entry["recipeSha256"]))
    val base = if (entry["baseUrl"] == JsonNull) null else entry.string("baseUrl")
    if (base != null && !base.safeBase()) incompatible("/baseUrl")
    val retention = Retention.entries.find { it.wire == entry.string("retention") } ?: incompatible("/retention")
    val digest = entry["inputSha256"]
    val html = when (retention) {
        Retention.SNAPSHOT -> files.checked("page-$index.html", DOCUMENT_BYTES, digest)
        Retention.REFERENCE -> approved?.checked(source.file, DOCUMENT_BYTES, digest)
            ?: throw ReplayFailure("INPUT_MISSING", "/retention")
        Retention.MISSING -> throw ReplayFailure("INPUT_MISSING", "/retention")
        Retention.REDACTED -> throw ReplayFailure("INPUT_REDACTED", "/retention")
    }
    val metadata = entry["capture"]?.let { it as? JsonObject ?: incompatible("/capture") }
    if (metadata != null) metadata.checkCapture(base, digest)
    val renderer = if (entry["rendererVersion"] == JsonNull) null else entry.string("rendererVersion")
    if (renderer != null && !Regex("[0-9a-f]{64}").matches(renderer)) incompatible("/rendererVersion")
    val proof = if ("planVersion" in entry) {
        if (renderer == null || metadata?.containsKey("kind") == true) incompatible("/planVersion")
        val plan = files.checked("plan-$index.json", DEFINITION_BYTES, entry["planSha256"])
        val checkpoints = files.checked("checkpoints-$index.json", DEFINITION_BYTES, entry["checkpointsSha256"])
        ActionProof(plan, checkpoints).also { it.verify(html.digest()) }
    } else null
    val page = Document(source.id, rule, html, base, metadata, renderer, proof)
    if (page.metadata(retention) != entry) incompatible()
    return page
}

private fun JsonObject.checkCapture(base: String?, digest: JsonElement?) {
    if (this["kind"] == JsonPrimitive("supplied")) {
        val suppliedBase = try {
            validateHandoff()
        } catch (failure: DefinitionException) {
            incompatible("/capture" + failure.pointer)
        } catch (failure: ReplayFailure) {
            incompatible("/capture" + failure.pointer)
        }
        if (suppliedBase != base) incompatible("/capture/finalUrl")
        if (this["sha256"] != digest) changed("/capture/sha256")
        return
    }
    if (keys != setOf("requestedUrl", "finalUrl", "capturedAt", "status", "requests", "sha256", "encoding") ||
        !string("requestedUrl").safeBase() || string("finalUrl") != base ||
        Instant.parseOrNull(string("capturedAt")) == null || this["status"] != JsonPrimitive(200) ||
        this["requests"] !in (1..REQUEST_LIMIT).map(::JsonPrimitive) || this["sha256"] != digest ||
        string("encoding") !in setOf("UTF-8", "ISO-8859-1")) incompatible("/capture")
}
