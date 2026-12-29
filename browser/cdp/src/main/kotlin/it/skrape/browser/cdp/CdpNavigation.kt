package it.skrape.browser.cdp

import it.skrape.browser.Navigation
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal class CdpNavigation(private val session: String, private val frame: String) {
    private var request: String? = null
    private var requestedLoader: String? = null
    private var readyLoader: String? = null
    private var response: JsonObject? = null
    private var pendingResponseHeaders = emptyMap<Int, JsonObject>()
    private var responseHeaders = emptyMap<Int, JsonObject>()

    fun receive(event: JsonObject) {
        if (event.text("sessionId") != session) return
        val data = event.getValue("params").jsonObject
        // A plan may also observe data requests. They never own the document's response or loader.
        if (data.isDataRequest()) return
        when (event.text("method")) {
            "Network.requestWillBeSent" -> if (data.text("frameId") == frame) beginRequest(data)
            "Network.responseReceived" -> if (data.text("frameId") == frame) receiveResponse(data)
            "Network.loadingFailed" -> if (data.text("requestId") == request && data.text("canceled") == "true") {
                requestedLoader = readyLoader
            }
            "Network.responseReceivedExtraInfo" -> receiveHeaders(data)
            "Page.lifecycleEvent" -> if (data.text("frameId") == frame && data.text("name") == "DOMContentLoaded") {
                readyLoader = data.text("loaderId")
            }
        }
    }

    private fun beginRequest(data: JsonObject) {
        if (request != data.text("requestId")) pendingResponseHeaders = emptyMap()
        request = data.text("requestId")
        requestedLoader = data.text("loaderId")
    }

    private fun receiveHeaders(data: JsonObject) {
        val id = data.text("requestId") ?: return
        val active = response?.text("requestId")
        if (id != request && id != active) return
        val entry = data.getValue("statusCode").jsonPrimitive.int to data.getValue("headers").jsonObject
        if (id == request) pendingResponseHeaders += entry
        if (id == active) responseHeaders += entry
    }

    private fun receiveResponse(data: JsonObject) {
        // A no-content submission keeps the active document. Its provisional loader will
        // never dispatch DOMContentLoaded. Keep the existing document's response as well.
        val status = data.getValue("response").jsonObject.getValue("status").jsonPrimitive.int
        if (status == HTTP_NO_CONTENT || status == HTTP_RESET_CONTENT) {
            if (data.text("requestId") == request) requestedLoader = readyLoader
        } else {
            response = data
            // Preserve a separate snapshot when a provisional request starts. ExtraInfo
            // arriving after the response also updates the active entry in receiveHeaders.
            responseHeaders = if (data.text("requestId") == request) pendingResponseHeaders else emptyMap()
        }
    }

    fun awaiting(loader: String): Boolean =
        readyLoader != loader && (requestedLoader == null || requestedLoader == loader)

    val loading: Boolean get() = requestedLoader != null && readyLoader != requestedLoader

    fun snapshot(loader: String?, url: String): Navigation? {
        val event = response?.takeIf { it.text("loaderId") == loader } ?: return null
        val document = event.getValue("response").jsonObject
        val responseUrl = document.text("url")?.takeIf { it.substringBefore('#') == url.substringBefore('#') }
        return responseUrl?.let {
            val status = document.getValue("status").jsonPrimitive.int
            val headers = responseHeaders[status] ?: document.getValue("headers").jsonObject
            Navigation(
                status,
                document.text("statusText").orEmpty(),
                headers.entries.flatMap { [name, value] ->
                    value.jsonPrimitive.content.split('\n').map { name to it }
                },
                responseUrl = responseUrl,
            )
        }
    }
}

private const val HTTP_NO_CONTENT = 204
private const val HTTP_RESET_CONTENT = 205
