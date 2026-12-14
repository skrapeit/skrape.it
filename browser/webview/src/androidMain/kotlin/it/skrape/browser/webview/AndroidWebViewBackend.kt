package it.skrape.browser.webview

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserCapabilities
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.BrowserStep
import it.skrape.browser.Navigation
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/** Renders in a detached Android WebView using the device's WebView provider. */
public class AndroidWebViewBackend(context: Context) : BrowserBackend {
    override fun capabilities(steps: List<BrowserStep>): BrowserCapabilities = webViewCapabilities()

    private val appContext = context.applicationContext

    @SuppressLint("SetJavaScriptEnabled")
    override suspend fun render(request: BrowserRequest): BrowserSnapshot = renderWithWebView(request) { input ->
        val view = WebView(appContext)
        val client = AndroidNavigationClient(WebViewSession())
        try {
            view.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = false
                allowContentAccess = false
            }
            view.webViewClient = client
            view.loadUrl(input.url)
            val page = renderDom(input.steps) { script ->
                client.session.awaitPage()
                evaluate(view, script)
            }
            client.session.withNavigation(page)
        } finally {
            if (!client.rendererGone) {
                view.stopLoading()
                view.webViewClient = WebViewClient()
            }
            view.destroy()
        }
    }
}

private class AndroidNavigationClient(val session: WebViewSession) : WebViewClient() {
    private var pendingHttpError: Navigation? = null
    var rendererGone = false
        private set

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val scheme = request.url.scheme
        return request.isForMainFrame && scheme != "http" && scheme != "https"
    }

    override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
        session.started()
        // Android can report the response before the corresponding page-start callback.
        session.navigation = pendingHttpError?.takeIf { it.responseUrl == url }
        pendingHttpError = null
    }

    override fun onPageFinished(view: WebView, url: String) {
        if (pendingHttpError?.responseUrl == url) pendingHttpError = null
        session.finished()
    }

    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
        if (request.isForMainFrame) session.failed(error.description.toString())
    }

    override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
        if (request.isForMainFrame) {
            val metadata = Navigation(
                status = response.statusCode,
                statusText = response.reasonPhrase,
                headers = response.responseHeaders.orEmpty().toList(),
                responseUrl = request.url.toString(),
            )
            pendingHttpError = metadata
            session.navigation = metadata
        }
    }

    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        rendererGone = true
        session.failed("Android WebView renderer exited")
        return true
    }
}

private suspend fun evaluate(view: WebView, script: String): String? = suspendCancellableCoroutine { continuation ->
    view.evaluateJavascript(script) { result ->
        if (continuation.isActive) {
            continuation.resumeWith(runCatching {
                result?.let { Json.parseToJsonElement(it).jsonPrimitive.contentOrNull }
            })
        }
    }
}
