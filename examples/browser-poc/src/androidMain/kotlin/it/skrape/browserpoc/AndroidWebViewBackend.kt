package it.skrape.browserpoc

import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.Navigation
import android.annotation.SuppressLint
import android.content.Context
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlin.coroutines.resume
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

class AndroidWebViewBackend(private val context: Context) : BrowserBackend {
    @SuppressLint("SetJavaScriptEnabled")
    override suspend fun render(request: BrowserRequest): BrowserSnapshot = withContext(Dispatchers.Main) {
        request.webViewTimeout { actions ->
            val view = WebView(context)
            val finished = CompletableDeferred<Unit>()
            var navigation: Navigation? = null
            try {
                view.settings.javaScriptEnabled = true
                view.settings.domStorageEnabled = true
                view.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String) {
                        finished.complete(Unit)
                    }

                    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                        if (request.isForMainFrame) {
                            finished.completeExceptionally(IllegalStateException(error.description.toString()))
                        }
                    }

                    override fun onReceivedHttpError(
                        view: WebView,
                        request: WebResourceRequest,
                        response: WebResourceResponse,
                    ) {
                        if (request.isForMainFrame) {
                            navigation = Navigation(
                                response.statusCode,
                                response.reasonPhrase,
                                response.responseHeaders.orEmpty().toList(),
                            )
                        }
                    }
                }
                view.loadUrl(request.url)
                finished.await()
                val html = renderDom(actions) { script ->
                    suspendCancellableCoroutine { continuation ->
                        view.evaluateJavascript(script) { result ->
                            if (continuation.isActive) {
                                continuation.resume(Json.parseToJsonElement(result).jsonPrimitive.contentOrNull)
                            }
                        }
                    }
                }
                BrowserSnapshot(html, view.url ?: request.url, navigation)
            } finally {
                view.stopLoading()
                view.webViewClient = WebViewClient()
                view.destroy()
            }
        }
    }
}
