package it.skrape.browser.cdp

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

internal abstract class CdpSession {
    private var nextId = 0
    var onEvent: suspend (JsonObject) -> Unit = {}

    // Resuming an intercepted request must not consume the reply to the pending navigation.
    suspend fun send(method: String, params: JsonObject?, session: String?): Int {
        val id = ++nextId
        val message = buildJsonObject {
            put("id", id)
            put("method", method)
            if (params != null) put("params", params)
            if (session != null) put("sessionId", session)
        }
        write(message)
        return id
    }

    suspend fun command(method: String, params: JsonObject? = null, session: String? = null): JsonObject {
        val id = send(method, params, session)
        while (true) {
            val reply = read()
            if (reply["id"]?.jsonPrimitive?.intOrNull == id) {
                val error = reply["error"]?.jsonObject
                if (error != null) throw BrowserFailure("$method: " + error.text("message"))
                return reply.getValue("result").jsonObject
            }
            dispatch(reply)
        }
    }

    suspend fun dispatchNextEvent() {
        dispatch(read())
    }

    private suspend fun dispatch(message: JsonObject) {
        if ("error" in message) throw BrowserFailure("CDP failed to resume an intercepted request")
        if ("method" in message) onEvent(message)
    }

    protected abstract suspend fun write(message: JsonObject)
    protected abstract suspend fun read(): JsonObject

    open suspend fun intercept(request: BrowserRequest, session: String, origin: String?) = Unit
}

internal fun JsonObject.isRelevant(): Boolean {
    val method = text("method")
    return "id" in this || method == "Fetch.requestPaused" || method == "Fetch.authRequired" ||
        method == "Page.lifecycleEvent" || method == "Network.responseReceivedExtraInfo" ||
        (method == "Network.requestWillBeSent" || method == "Network.responseReceived") &&
        getValue("params").jsonObject.text("type") == "Document"
}

internal fun JsonObject.text(name: String): String? = get(name)?.jsonPrimitive?.content
