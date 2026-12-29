package it.skrape.browser.remote

import it.skrape.browser.BrowserPlan
import it.skrape.browser.BrowserPlanExecutor
import it.skrape.browser.BrowserRequest
import it.skrape.browser.UnsupportedBrowserOperation
import it.skrape.browser.UnsupportedBrowserOption
import it.skrape.browser.validate
import it.skrape.fetcher.requestTimeoutMillis
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

internal const val PLAN_VERSION = 3
internal const val MAX_REQUEST_BYTES = 64 * 1024
private const val MAX_OPERATIONS = 64

internal fun BrowserPlanExecutor.advertise(maxTimeout: Duration): String = buildJsonObject {
    put("version", PLAN_VERSION)
    put("maxTimeoutMillis", requestTimeoutMillis(maxTimeout))
    put("maxOperations", MAX_OPERATIONS)
    put("maxBytes", MAX_REQUEST_BYTES)
    val mode = capabilities()
    put("capabilities", buildJsonArray {
        planActions.forEach { (action, id) ->
            if (mode.actions?.contains(action) != false) add(JsonPrimitive(id))
        }
        planConditions.intersect(supportedConditions).forEach { add(JsonPrimitive(it)) }
    })
}.toString()

internal fun BrowserPlan.checkOffer(offer: JsonObject): Int {
    offer.only("version", "maxTimeoutMillis", "maxOperations", "maxBytes", "capabilities")
    val offered = offer.required("capabilities").jsonArray.map { it.asString() }.toSet()
    operations.forEachIndexed { index, operation ->
        if (operation.identifier(index) !in offered) throw UnsupportedBrowserOperation(index, operation)
    }
    if (operations.size > offer.integer("maxOperations") ||
        requestTimeoutMillis(request.timeout) > offer.integer("maxTimeoutMillis")
    ) {
        throw UnsupportedBrowserOption("Remote renderer", "the requested plan size or timeout")
    }
    return minOf(MAX_REQUEST_BYTES, offer.integer("maxBytes"))
}

internal fun BrowserPlan.encodePlan(timeout: Duration, maxBytes: Int): String {
    val body = buildJsonObject {
        put("version", PLAN_VERSION)
        put("url", request.url)
        put("timeoutMillis", requestTimeoutMillis(timeout))
        put("operations", buildJsonArray {
            operations.forEachIndexed { index, operation -> add(operation.encodeOperation(index)) }
        })
    }.toString()
    require(body.encodeToByteArray().size <= maxBytes) { "Remote plan exceeds the request size limit" }
    return body
}

internal fun decodePlan(body: String): BrowserPlan {
    val root = planEnvelope(body)
    root.only("version", "url", "timeoutMillis", "operations")
    val request = BrowserRequest(url = root.string("url"), timeout = root.integer("timeoutMillis").milliseconds)
    request.validate()
    val operations = root.required("operations").jsonArray
    require(operations.size <= MAX_OPERATIONS)
    return BrowserPlan(request, operations.mapIndexed(::decodeOperation))
}

internal fun planRejection(index: Int, reason: String): String = buildJsonObject {
    put("version", PLAN_VERSION)
    put("index", index)
    put("reason", reason)
}.toString()

internal fun JsonObject.only(vararg names: String) {
    require(keys == names.toSet()) { "Unexpected plan fields" }
}

internal fun JsonObject.literal(name: String): JsonPrimitive =
    required(name).jsonPrimitive.also { require(!it.isString) }

internal fun JsonObject.integer(name: String): Int {
    val token = literal(name).content
    require(token == "0" || token.isNotEmpty() && token[0] in '1'..'9' && token.all { it in '0'..'9' })
    return token.toInt()
}

@OptIn(ExperimentalSerializationApi::class)
private val decoder = Json {
    maxNestingDepth = 8
    exceptionsWithDebugInfo = false
}

internal fun planEnvelope(body: String): JsonObject {
    val root = decoder.parseToJsonElement(body).jsonObject
    require(root.integer("version") == PLAN_VERSION)
    // Parsing into a tree silently collapses duplicate keys, including escaped spellings.
    require(root.memberCount() == body.memberCount())
    return root
}

private fun JsonElement.memberCount(): Int = when (this) {
    is JsonObject -> size + values.sumOf { it.memberCount() }
    is JsonArray -> sumOf { it.memberCount() }
    is JsonPrimitive -> 0
}

private fun String.memberCount(): Int {
    var count = 0
    var quoted = false
    var escaped = false
    for (char in this) {
        when {
            quoted && char < ' ' -> throw IllegalArgumentException("Invalid control character")
            escaped -> escaped = false
            quoted && char == '\\' -> escaped = true
            char == '"' -> quoted = !quoted
            !quoted && char == ':' -> count++
        }
    }
    return count
}
