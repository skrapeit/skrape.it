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
    private val rawHeaders = mutableMapOf<Int, JsonObject>()

    fun receive(event: JsonObject) {
        if (event.text("sessionId") != session) return
        val data = event.getValue("params").jsonObject
        when (event.text("method")) {
            "Network.requestWillBeSent" -> if (data.text("frameId") == frame) {
                if (request != data.text("requestId")) rawHeaders.clear()
                request = data.text("requestId")
                requestedLoader = data.text("loaderId")
            }
            "Network.responseReceived" -> if (data.text("frameId") == frame) response = data
            "Network.responseReceivedExtraInfo" -> if (request == data.text("requestId")) {
                rawHeaders[data.getValue("statusCode").jsonPrimitive.int] = data.getValue("headers").jsonObject
            }
            "Page.lifecycleEvent" -> if (data.text("frameId") == frame && data.text("name") == "DOMContentLoaded") {
                readyLoader = data.text("loaderId")
            }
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
            val headers = rawHeaders[status]?.takeIf { event.text("requestId") == request }
                ?: document.getValue("headers").jsonObject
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
