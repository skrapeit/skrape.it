package it.skrape.browser.remote

import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.BrowserEvaluation
import it.skrape.browser.Navigation
import it.skrape.fetcher.Cookie
import it.skrape.fetcher.Domain
import it.skrape.fetcher.Expires
import it.skrape.fetcher.SameSite
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

internal fun encodeSnapshot(
    snapshot: BrowserSnapshot,
    version: Int = PROTOCOL_VERSION,
    result: BrowserEvaluation? = null,
): String = buildJsonObject {
    put("version", version)
    put("url", snapshot.url)
    put("html", snapshot.html)
    snapshot.navigation?.let { put("navigation", it.encode()) }
    if (result != null) {
        put("result", buildJsonObject {
            put("index", result.stepIndex)
            put("json", result.json)
        })
    }
}.toString()

internal fun decodeSnapshot(body: String, version: Int = PROTOCOL_VERSION): BrowserSnapshot =
    Json.parseToJsonElement(body).jsonObject.decodeSnapshot(version)

internal fun JsonObject.decodeSnapshot(version: Int): BrowserSnapshot {
    require(required("version").jsonPrimitive.int == version) { "Unsupported browser protocol version" }
    return BrowserSnapshot(string("html"), string("url"), get("navigation")?.jsonObject?.decodeNavigation())
}

private fun Navigation.encode(): JsonObject = buildJsonObject {
    put("status", status)
    put("statusText", statusText)
    responseUrl?.let { put("responseUrl", it) }
    put("headers", buildJsonArray {
        headers.forEach { [name, value] ->
            add(buildJsonArray {
                add(JsonPrimitive(name))
                add(JsonPrimitive(value))
            })
        }
    })
    cookies?.let { entries -> put("cookies", buildJsonArray { entries.forEach { add(it.encode()) } }) }
}

private fun JsonObject.decodeNavigation(): Navigation = Navigation(
    status = required("status").jsonPrimitive.int,
    statusText = string("statusText"),
    headers = required("headers").jsonArray.map { header ->
        val pair = header.jsonArray
        require(pair.size == 2) { "Expected a name and value for every response header" }
        pair[0].asString() to pair[1].asString()
    },
    cookies = get("cookies")?.jsonArray?.map { it.jsonObject.decodeCookie() },
    responseUrl = get("responseUrl")?.asString(),
)

private fun Cookie.encode(): JsonObject = buildJsonObject {
    put("name", name)
    put("value", value)
    (expires as? Expires.Date)?.let { put("expires", it.date) }
    maxAge?.let { put("maxAge", it) }
    put("domain", domain.domain)
    put("includesSubdomains", domain.includesSubdomains)
    put("path", path)
    put("sameSite", sameSite.name)
    put("secure", secure)
    put("httpOnly", httpOnly)
}

private fun JsonObject.decodeCookie(): Cookie = Cookie(
    name = string("name"),
    value = string("value"),
    expires = get("expires")?.asString()?.let { Expires.Date(it) } ?: Expires.Session,
    maxAge = get("maxAge")?.jsonPrimitive?.int,
    domain = Domain(string("domain"), required("includesSubdomains").jsonPrimitive.boolean),
    path = string("path"),
    sameSite = SameSite.valueOf(string("sameSite")),
    secure = required("secure").jsonPrimitive.boolean,
    httpOnly = required("httpOnly").jsonPrimitive.boolean,
)
