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

internal class OfflineTools(private val documents: Map<String, String>) {
    private var latest: VerifiedRun? = null

    fun list(): JsonObject = toolSchemas(documents.keys)

    fun call(name: String, arguments: JsonObject): JsonObject? = try {
        when (name) {
            INSPECT_PAGE -> inspect(arguments)
            EXTRACT_ROWS -> extract(arguments)
            EXPLAIN_RESULT -> explain(arguments)
            else -> null
        }
    } catch (failure: DefinitionException) {
        failure(failure.code.name, failure.pointer)
    } catch (failure: InputFailure) {
        failure(failure.reason.name)
    } catch (failure: ToolFailure) {
        failure(failure.code)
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
        args.only("run", "continuation")
        val requested = args.text("run") ?: invalid()
        val verified = latest?.takeIf { it.run == requested } ?: denied()
        return result("explanation", verified.pages.single().explanation(verified.run, args.optional("continuation")))
    }
}

private fun failure(code: String, pointer: String = ""): JsonObject = result("error", buildJsonObject {
    put("code", code)
    put("pointer", pointer)
})

private fun result(name: String, payload: JsonObject): JsonObject {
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
