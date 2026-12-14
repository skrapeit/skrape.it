package it.skrape.browserpoc

import it.skrape.browser.BrowserAction
import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserCapabilities
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.BrowserStep
import it.skrape.browser.BrowserSupport
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.NavigationCapabilities
import it.skrape.browser.skrape
import it.skrape.browser.validate
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.WebExtension

class GeckoViewBackend(private val runtime: GeckoRuntime) : BrowserBackend {
    override fun capabilities(steps: List<BrowserStep>): BrowserCapabilities = BrowserCapabilities(
        backend = "GeckoView",
        actions = BrowserAction.entries.toSet() - BrowserAction.PRESS,
        navigation = NavigationCapabilities(BrowserSupport.UNSUPPORTED),
    )

    override suspend fun render(request: BrowserRequest): BrowserSnapshot = withContext(Dispatchers.Main) {
        request.validate()
        capabilities(request.steps).validate(request.steps)
        val message = JSONObject(request.encodeGeckoRequest().toString())
        withTimeoutOrNull(request.timeoutMillis.toLong()) {
            val extension = runtime.webExtensionController.ensureBuiltIn(
                "resource://android/assets/skrape-gecko/", "browser-poc@skrape.it",
            ).await()
            val contextId = UUID.randomUUID().toString()
            val session = GeckoSession(GeckoSessionSettings.Builder().contextId(contextId).build())
            val result = CompletableDeferred<BrowserSnapshot>()
            val delegate = object : WebExtension.MessageDelegate {
                override fun onConnect(port: WebExtension.Port) {
                    port.setDelegate(object : WebExtension.PortDelegate {
                        override fun onPortMessage(message: Any, port: WebExtension.Port) {
                            val snapshot = runCatching {
                                val fields = message as JSONObject
                                check(!fields.has("error")) { fields.getString("error") }
                                BrowserSnapshot(fields.getString("html"), fields.getString("url"))
                            }
                            snapshot.fold(result::complete, result::completeExceptionally)
                        }
                    })
                    port.postMessage(message)
                }
            }

            try {
                session.contentDelegate = object : GeckoSession.ContentDelegate {}
                session.open(runtime)
                session.webExtensionController.setMessageDelegate(extension, delegate, "skrape_browser")
                session.loadUri(request.url)
                result.await()
            } finally {
                session.webExtensionController.setMessageDelegate(extension, null, "skrape_browser")
                session.close()
                runtime.storageController.clearDataForSessionContext(contextId)
            }
        } ?: throw BrowserTimeout("GeckoView navigation or browser steps timed out")
    }
}

private suspend fun <T : Any> GeckoResult<T>.await(): T = suspendCancellableCoroutine { continuation ->
    accept(
        { value ->
            if (continuation.isActive) {
                if (value != null) continuation.resume(value)
                else continuation.resumeWithException(IllegalStateException("GeckoView returned no extension"))
            }
        },
        { error ->
            if (continuation.isActive) continuation.resumeWithException(error ?: IllegalStateException("GeckoView extension installation failed"))
        },
    )
}
