package it.skrape.browser.cdp

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserNavigationKind
import it.skrape.browser.BrowserObservation
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** One main-frame click. Consume events on the command thread, without issuing nested CDP commands. */
internal class CdpObserver(
    private val operation: BrowserObservation,
    private val frame: String,
    private val originalLoader: String?,
) {
    var matched: Boolean = false
        private set

    private val requests = mutableMapOf<String, Boolean>()
    private var documentRequest: String? = null
    private var pendingLoader: String? = null
    private var committedLoader: String? = null
    private var activeLoader: String? = originalLoader

    fun receive(event: JsonObject) {
        if (matched) return
        val data = event.getValue("params").jsonObject
        val method = event.text("method")
        if (method == "Page.frameNavigated") {
            commit(data.getValue("frame").jsonObject)
        } else if (method == "Network.loadingFailed") {
            requests.remove(data.text("requestId"))
        } else if (data.text("frameId") == frame) {
            if (method == "Network.requestWillBeSent" && data.text("type") == "Document") beginDocument(data)
            matched = when (operation) {
                is BrowserObservation.Navigation -> navigate(operation.kind, method, data)
                is BrowserObservation.Response -> response(operation, method, data)
            }
        }
    }

    private fun navigate(kind: BrowserNavigationKind, method: String?, data: JsonObject): Boolean {
        if (kind != BrowserNavigationKind.DOCUMENT) {
            val type = if (kind == BrowserNavigationKind.FRAGMENT) "fragment" else "historyApi"
            return activeLoader == originalLoader && method == "Page.navigatedWithinDocument" &&
                data.text("navigationType") == type && data.text("url") == operation.url
        }
        return method == "Page.lifecycleEvent" && data.text("name") == "DOMContentLoaded" &&
            committedLoader != null && data.text("loaderId") == committedLoader
    }

    private fun beginDocument(data: JsonObject) {
        val id = data.text("requestId") ?: return
        // A redirect of a request that predates the click is still an old request.
        if ("redirectResponse" !in data || id == documentRequest) {
            documentRequest = id
            pendingLoader = data.text("loaderId")
        }
    }

    private fun commit(document: JsonObject) {
        if (document.text("id") != frame || "parentId" in document) return
        // Retire the old document's requests. The destination can fetch during parsing,
        // before DOMContentLoaded. Follow only a document request observed after arming.
        requests.clear()
        activeLoader = document.text("loaderId")?.takeIf {
            it == pendingLoader && it != originalLoader && "unreachableUrl" !in document
        }
        val url = document.text("url").orEmpty() + document.text("urlFragment").orEmpty()
        committedLoader = activeLoader?.takeIf { url == operation.url }
        pendingLoader = null
        documentRequest = null
    }

    private fun response(target: BrowserObservation.Response, method: String?, data: JsonObject): Boolean {
        if (activeLoader == null || data.text("loaderId") != activeLoader || !data.isDataRequest()) return false
        val id = checkNotNull(data.text("requestId"))
        return when (method) {
            "Network.requestWillBeSent" -> {
                remember(id, data, target)
                false
            }
            "Network.responseReceived" -> {
                val response = data.getValue("response").jsonObject
                requests.remove(id) == true && response.text("url") == target.url &&
                    response.getValue("status").jsonPrimitive.intOrNull == target.status
            }
            else -> false
        }
    }

    private fun remember(id: String, data: JsonObject, target: BrowserObservation.Response) {
        if ("redirectResponse" in data && id !in requests) return
        if (id !in requests && requests.size >= MAX_PENDING_REQUESTS) {
            throw BrowserFailure("Too many pending browser requests")
        }
        val request = data.getValue("request").jsonObject
        requests[id] = request.text("method") == target.method && request.text("url") == target.url
    }
}

private const val MAX_PENDING_REQUESTS = 256
