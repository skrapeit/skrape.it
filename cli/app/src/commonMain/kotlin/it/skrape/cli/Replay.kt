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
        val report = if (replacement == null) Report(format, run = verified.run) else Report(format)
        for (page in verified.pages) {
            report.evaluate(if (replacement == null) page else Document(page.id, replacement, page.html, page.base, page.capture))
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
    val manifest = readDefinition(files.read("manifest.json", DEFINITION_BYTES))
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
    // Regenerate the entire canonical stream before releasing any rows. No stored values are executed.
    var offset = 0
    val verifier = Report(null, run = run) { line ->
        if (!results.startsWith(line, offset)) changed("/results.jsonl")
        offset += line.length
    }
    pages.forEach(verifier::evaluate)
    verifier.finish()
    if (offset != results.length) changed("/results.jsonl")
    VerifiedRun(run, pages)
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
    val retention = entry.string("retention")
    val digest = entry["inputSha256"]
    val html = when (retention) {
        "snapshot" -> files.checked("page-$index.html", DOCUMENT_BYTES, digest)
        "reference" -> approved?.checked(source.file, DOCUMENT_BYTES, digest)
            ?: throw ReplayFailure("INPUT_MISSING", "/retention")
        "missing" -> throw ReplayFailure("INPUT_MISSING", "/retention")
        "redacted" -> throw ReplayFailure("INPUT_REDACTED", "/retention")
        else -> incompatible("/retention")
    }
    val metadata = entry["capture"]?.let { it as? JsonObject ?: incompatible("/capture") }
    if (metadata != null) metadata.checkCapture(base, digest)
    val page = Document(source.id, rule, html, base, metadata)
    if (page.metadata(retention) != entry) incompatible()
    return page
}

private fun JsonObject.checkCapture(base: String?, digest: JsonElement?) {
    if (keys != setOf("requestedUrl", "finalUrl", "capturedAt", "status", "requests", "sha256", "encoding") ||
        !string("requestedUrl").safeBase() || string("finalUrl") != base ||
        Instant.parseOrNull(string("capturedAt")) == null || this["status"] != JsonPrimitive(200) ||
        this["requests"] !in (1..REQUEST_LIMIT).map(::JsonPrimitive) || this["sha256"] != digest ||
        string("encoding") !in setOf("UTF-8", "ISO-8859-1")) incompatible("/capture")
}
