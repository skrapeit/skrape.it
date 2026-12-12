package it.skrape.browserpoc

import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.Navigation
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCSignatureOverride
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSError
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSURL
import platform.Foundation.NSURLRequest
import platform.WebKit.WKNavigation
import platform.WebKit.WKNavigationDelegateProtocol
import platform.WebKit.WKNavigationResponse
import platform.WebKit.WKNavigationResponsePolicy
import platform.WebKit.WKWebView
import platform.WebKit.WKWebViewConfiguration
import platform.WebKit.WKWebsiteDataStore
import platform.darwin.NSObject

@OptIn(ExperimentalForeignApi::class)
class WkWebViewBackend : BrowserBackend {
    override suspend fun render(request: BrowserRequest): BrowserSnapshot = withContext(Dispatchers.Main) {
        request.webViewTimeout { actions ->
            val config = WKWebViewConfiguration().apply {
                websiteDataStore = WKWebsiteDataStore.nonPersistentDataStore()
            }
            val view = WKWebView(CGRectMake(0.0, 0.0, 800.0, 600.0), config)
            val delegate = NavigationDelegate()
            try {
                view.navigationDelegate = delegate
                val url = requireNotNull(NSURL.URLWithString(request.url)) { "Invalid URL" }
                view.loadRequest(NSURLRequest.requestWithURL(url))
                delegate.finished.await()
                val html = renderDom(actions) { script ->
                    suspendCancellableCoroutine { continuation ->
                        view.evaluateJavaScript(script) { value, error ->
                            if (continuation.isActive) {
                                if (error == null) continuation.resume(value as? String)
                                else continuation.resumeWithException(IllegalStateException(error.localizedDescription))
                            }
                        }
                    }
                }
                BrowserSnapshot(html, view.URL?.absoluteString ?: request.url, delegate.navigation)
            } finally {
                view.stopLoading()
                view.navigationDelegate = null
            }
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
private class NavigationDelegate : NSObject(), WKNavigationDelegateProtocol {
    val finished = CompletableDeferred<Unit>()
    var navigation: Navigation? = null

    override fun webView(
        webView: WKWebView,
        decidePolicyForNavigationResponse: WKNavigationResponse,
        decisionHandler: (WKNavigationResponsePolicy) -> Unit,
    ) {
        if (decidePolicyForNavigationResponse.forMainFrame) {
            val response = decidePolicyForNavigationResponse.response as? NSHTTPURLResponse
            if (response != null) {
                navigation = Navigation(
                    response.statusCode.toInt(),
                    headers = response.allHeaderFields.entries.map { (name, value) -> name.toString() to value.toString() },
                )
            }
        }
        decisionHandler(WKNavigationResponsePolicy.WKNavigationResponsePolicyAllow)
    }

    override fun webView(webView: WKWebView, didFinishNavigation: WKNavigation?) {
        finished.complete(Unit)
    }

    @ObjCSignatureOverride
    override fun webView(webView: WKWebView, didFailNavigation: WKNavigation?, withError: NSError) {
        finished.completeExceptionally(IllegalStateException(withError.localizedDescription))
    }

    @ObjCSignatureOverride
    override fun webView(webView: WKWebView, didFailProvisionalNavigation: WKNavigation?, withError: NSError) {
        finished.completeExceptionally(IllegalStateException(withError.localizedDescription))
    }
}
