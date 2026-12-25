package it.skrape.browser.cdp

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** One interception session for origin-scoped headers and proxy authentication. */
internal class CdpInterception(
    request: BrowserRequest,
    private val session: String,
    private val connection: CdpConnection,
    private val origin: String?,
) {
    private val headers = request.headers
    private val credentials = request.proxyConfig?.takeIf { it.username != null }
    private val attempted = mutableSetOf<String>()

    suspend fun enable() {
        if (credentials == null && headers.isEmpty()) return
        connection.command("Fetch.enable", buildJsonObject {
            put("handleAuthRequests", credentials != null)
        }, session)
    }

    suspend fun receive(event: JsonObject) {
        if (event.text("sessionId") != session) return
        val data = event.getValue("params").jsonObject
        when (event.text("method")) {
            "Fetch.requestPaused" -> connection.send("Fetch.continueRequest", buildJsonObject {
                put("requestId", data.text("requestId"))
                // CDP applies header overrides only to this hop. Re-check the URL after every redirect.
                val request = data.getValue("request").jsonObject
                if (origin != null && request.text("url")?.startsWith(origin) == true) {
                    put("headers", mergeHeaders(request.getValue("headers").jsonObject))
                }
            }, session)
            "Fetch.authRequired" -> connection.send("Fetch.continueWithAuth", buildJsonObject {
                val id = checkNotNull(data.text("requestId"))
                put("requestId", id)
                put("authChallengeResponse", answer(id, data.getValue("authChallenge").jsonObject))
            }, session)
        }
    }

    private fun mergeHeaders(original: JsonObject): JsonArray {
        val merged = sortedMapOf<String, String>(String.CASE_INSENSITIVE_ORDER)
        original.forEach { (key, value) -> merged[key] = value.jsonPrimitive.content }
        merged.putAll(headers)
        return JsonArray(merged.map { [name, value] ->
            buildJsonObject {
                put("name", name)
                put("value", value)
            }
        })
    }

    private fun answer(id: String, challenge: JsonObject): JsonObject = buildJsonObject {
        if (credentials != null && challenge.text("source") == "Proxy") {
            val endpoint = challenge.text("origin")?.removeSuffix("/")?.removeSuffix(":80")
            if (!endpoint.equals(credentials.endpoint.removeSuffix(":80"), ignoreCase = true) || !attempted.add(id)) {
                throw BrowserFailure("Chromium proxy authentication failed")
            }
            put("response", "ProvideCredentials")
            put("username", credentials.username)
            put("password", credentials.password)
        } else {
            put("response", "CancelAuth")
        }
    }
}
