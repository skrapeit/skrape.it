package it.skrape.cli

import kotlinx.serialization.json.*
import kotlin.uuid.Uuid

private class ToolFailure(val code: String) : Exception()

private fun invalid(): Nothing = throw ToolFailure("INVALID_INPUT")
private fun denied(): Nothing = throw ToolFailure("DENIED")

private fun JsonObject.only(vararg names: String) {
    if (keys.any { it !in names }) invalid()
}

private fun JsonObject.optional(name: String): String? =
    if (name in keys) text(name) ?: invalid() else null

private fun JsonObject.budget(name: String, allowed: IntRange, default: Int): Int {
    if (name !in keys) return default
    val number = (get(name) as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull
    return number?.takeIf { it in allowed } ?: throw ToolFailure("INVALID_LIMIT")
}

internal class McpTools(
    private val documents: Map<String, String>,
    private val job: Refresh? = null,
) {
    private var latest: VerifiedRun? = null

    fun list(): JsonObject = job?.let { jobSchemas(it.id, it.sources, it.online, it.localPlan) } ?: toolSchemas(documents.keys)

    fun call(name: String, arguments: JsonObject): JsonObject? = try {
        if (job != null) jobCall(job, name, arguments) else when (name) {
            INSPECT_PAGE -> inspect(arguments)
            EXTRACT_ROWS -> extract(arguments)
            EXPLAIN_RESULT -> explain(arguments)
            else -> null
        }
    } catch (failure: ReplayFailure) {
        failure(failure.code, failure.pointer)
    } catch (failure: DefinitionException) {
        failure(failure.code.name, failure.pointer)
    } catch (failure: InputFailure) {
        failure(failure.reason.name)
    } catch (failure: ToolFailure) {
        failure(failure.code)
    }

    private fun jobCall(job: Refresh, name: String, args: JsonObject): JsonObject? = when (name) {
        RUN_JOB -> {
            args.only("job", "jobVersion", "require", "requireOne", "retry", "previous")
            if (args.text("job") != job.id) denied()
            if (args["jobVersion"].countAt("/jobVersion") != 1L) throw ToolFailure("UNSUPPORTED_VERSION")
            val required = args["require"]?.let { value ->
                val field = value as? JsonObject ?: invalid()
                field.only("source", "field", "value")
                Requirement(field.text("source") ?: invalid(), field.text("field") ?: invalid(), field.text("value") ?: invalid())
            }
            val singles = args["requireOne"]?.let { values ->
                if (values !is JsonArray || values.isEmpty()) invalid()
                values.map { (it as? JsonPrimitive)?.takeIf { item -> item.isString }?.content ?: invalid() }
            }.orEmpty()
            val batch = job.execute(requirements(required, singles), args.optional("retry"), args.optional("previous"))
            val answer = result("refresh", batch.json)
            latest = batch.verified
            answer
        }
        EXPLAIN_RESULT -> explain(args)
        else -> null
    }

    private fun document(handle: String): String = documents[handle] ?: denied()

    private fun inspect(args: JsonObject): JsonObject {
        args.only("document", "sku", "limit", "maxBytes")
        val markup = document(args.text("document") ?: invalid())
        val sku = args.optional("sku")
        if (sku != null && !skuPattern.matches(sku)) invalid()
        val count = args.budget("limit", candidateLimits, DEFAULT_COUNT)
        val maximum = args.budget("maxBytes", inspectionLimits, DEFAULT_BYTES)
        return result("inspection", inspectDocument(markup, sku, count, maximum))
    }

    private fun extract(args: JsonObject): JsonObject {
        args.only("document", "recipe")
        val handle = args.text("document") ?: invalid()
        val markup = document(handle)
        val recipe = args["recipe"] as? JsonObject ?: invalid()
        val page = Document(handle, Recipe.parse(recipe.toString()), markup, null)
        val run = "r${Uuid.random()}"
        val records = mutableListOf<JsonObject>()
        val report = Report(null, run = run, retained = true) { records += it }
        report.evaluate(page)
        report.finish()
        val response = buildJsonObject {
            put("results", JsonArray(listOf(records.first())))
            put("summary", records.last())
        }
        val answer = result("report", response)
        latest = VerifiedRun(run, listOf(page))
        return answer
    }

    private fun explain(args: JsonObject): JsonObject {
        if (job == null) args.only("run", "continuation") else args.only("run", "source", "continuation")
        val source = if (job == null) null else args.text("source") ?: invalid()
        val requested = args.text("run") ?: invalid()
        val verified = latest?.takeIf { it.run == requested } ?: denied()
        if (source != null && "continuation" !in args) {
            job?.explainFailure(requested, source)?.let { return result("explanation", it) }
        }
        val page = verified.pages.singleOrNull { source == null || it.id == source } ?: denied()
        return result("explanation", page.explanation(verified.run, args.optional("continuation")))
    }
}

private fun failure(code: String, pointer: String = ""): JsonObject = result("error", buildJsonObject {
    put("code", code)
    put("pointer", pointer)
})

internal fun result(name: String, payload: JsonObject): JsonObject {
    val structured = buildJsonObject {
        put("untrusted", true)
        put(name, payload)
    }
    val text = structured.toString()
    if (text.encodeToByteArray().size > MCP_RESULT_BYTES) throw ToolFailure("LIMIT_REACHED")
    return buildJsonObject {
        put("isError", name == "error")
        put("structuredContent", structured)
        putJsonArray("content") {
            addJsonObject {
                put("type", "text")
                put("text", text)
            }
        }
    }
}
