package it.skrape.browser.remote

import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserCapabilities
import it.skrape.browser.BrowserStep
import it.skrape.browser.Key
import it.skrape.browser.ProxyCapabilities
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import it.skrape.fetcher.requestTimeoutMillis
import kotlin.time.Duration.Companion.milliseconds

internal const val PROTOCOL_VERSION = 1
private const val PROFILE_VERSION = 2
internal val remoteCapabilities = BrowserCapabilities("Remote renderer", proxy = ProxyCapabilities(profiles = true))

internal val BrowserRequest.wireVersion: Int
    get() = if (proxyProfile == null) PROTOCOL_VERSION else PROFILE_VERSION

internal fun encodeRequest(request: BrowserRequest): String = buildJsonObject {
    remoteCapabilities.validate(request)
    put("version", request.wireVersion)
    request.proxyProfile?.let { put("proxyProfile", it) }
    put("url", request.url)
    put("timeoutMillis", requestTimeoutMillis(request.timeout))
    put("steps", buildJsonArray { request.steps.forEach { add(it.encode()) } })
}.toString()

internal fun decodeRequest(body: String): BrowserRequest = Json.parseToJsonElement(body).jsonObject.run {
    val profile = get("proxyProfile")?.asString()
    require(keys.all { it in REQUEST_FIELDS }) { "Unknown browser request field" }
    require(required("version").jsonPrimitive.int == if (profile == null) PROTOCOL_VERSION else PROFILE_VERSION) {
        "Unsupported browser protocol version"
    }
    BrowserRequest(
        url = string("url"),
        steps = required("steps").jsonArray.mapIndexed { index, step -> step.jsonObject.decodeStep(index) },
        timeout = required("timeoutMillis").jsonPrimitive.int.milliseconds,
        proxyProfile = profile,
    ).also { remoteCapabilities.validate(it) }
}

private val REQUEST_FIELDS = setOf("version", "url", "steps", "timeoutMillis", "proxyProfile")

private fun BrowserStep.encode(): JsonObject = buildJsonObject {
    if (this@encode is BrowserStep.Element) put("selector", selector)
    when (this@encode) {
        is BrowserStep.WaitFor -> put("type", "wait")
        is BrowserStep.Click -> put("type", "click")
        is BrowserStep.Fill -> {
            put("type", "fill")
            put("value", value)
        }
        is BrowserStep.Press -> {
            put("type", "press")
            put("key", key.name)
        }
        is BrowserStep.JavaScript -> {
            put("type", "javascript")
            put("source", source)
        }
    }
}

internal class UnknownRemoteAction(val stepIndex: Int) :
    IllegalArgumentException("Unsupported browser action at step ${stepIndex + 1}")

private fun JsonObject.decodeStep(index: Int): BrowserStep = when (string("type")) {
    "wait" -> BrowserStep.WaitFor(string("selector"))
    "click" -> BrowserStep.Click(string("selector"))
    "fill" -> BrowserStep.Fill(string("selector"), string("value"))
    "press" -> {
        val key = string("key")
        BrowserStep.Press(Key.entries.firstOrNull { it.name == key } ?: throw UnknownRemoteAction(index))
    }
    "javascript" -> BrowserStep.JavaScript(string("source"))
    else -> throw UnknownRemoteAction(index)
}

internal fun JsonObject.required(name: String): JsonElement = requireNotNull(get(name)) { "Missing field $name" }

internal fun JsonObject.string(name: String): String = required(name).asString()

internal fun JsonElement.asString(): String = jsonPrimitive.also {
    require(it.isString) { "Expected a JSON string" }
}.content
