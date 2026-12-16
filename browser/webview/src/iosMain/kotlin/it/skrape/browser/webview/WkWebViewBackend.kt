package it.skrape.browser.webview

import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserCapabilities
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.BrowserStep
import it.skrape.browser.Navigation
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCSignatureOverride
import kotlinx.coroutines.suspendCancellableCoroutine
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
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Renders in a detached WKWebView with a fresh in-memory website data store. */
@OptIn(ExperimentalForeignApi::class)
public class WkWebViewBackend : BrowserBackend {
    override fun capabilities(steps: List<BrowserStep>): BrowserCapabilities = webViewCapabilities()

    override suspend fun render(request: BrowserRequest): BrowserSnapshot = renderWithWebView(request) { input ->
        (val url, val steps) = input
        val config = WKWebViewConfiguration().apply {
            websiteDataStore = WKWebsiteDataStore.nonPersistentDataStore()
        }
        val view = WKWebView(CGRectMake(0.0, 0.0, VIEWPORT_WIDTH, VIEWPORT_HEIGHT), config)
        val delegate = WkNavigationDelegate(WebViewSession())
        try {
            view.navigationDelegate = delegate
            val target = requireNotNull(NSURL.URLWithString(url)) { "Expected an HTTP(S) URL" }
            view.loadRequest(NSURLRequest.requestWithURL(target))
            val page = renderDom(steps) { script ->
                delegate.session.awaitPage()
                view.evaluate(script)
            }
            delegate.session.withNavigation(page)
        } finally {
            view.navigationDelegate = null
            view.stopLoading()
        }
    }
}

private class WkNavigationDelegate(val session: WebViewSession) : NSObject(), WKNavigationDelegateProtocol {
    @ObjCSignatureOverride
    override fun webView(webView: WKWebView, didStartProvisionalNavigation: WKNavigation?) {
        session.started()
    }

    override fun webView(
        webView: WKWebView,
        decidePolicyForNavigationResponse: WKNavigationResponse,
        decisionHandler: (WKNavigationResponsePolicy) -> Unit,
    ) {
        if (decidePolicyForNavigationResponse.forMainFrame) {
            val response = decidePolicyForNavigationResponse.response as? NSHTTPURLResponse
            if (response != null) {
                session.navigation = Navigation(
                    status = response.statusCode.toInt(),
                    headers = response.allHeaderFields.entries.map { [name, value] ->
                        name.toString() to value.toString()
                    },
                    responseUrl = response.URL?.absoluteString,
                )
            }
        }
        decisionHandler(WKNavigationResponsePolicy.WKNavigationResponsePolicyAllow)
    }

    @ObjCSignatureOverride
    override fun webView(webView: WKWebView, didFinishNavigation: WKNavigation?) {
        session.finished()
    }

    @ObjCSignatureOverride
    override fun webView(webView: WKWebView, didFailNavigation: WKNavigation?, withError: NSError) {
        session.failed(withError.localizedDescription)
    }

    @ObjCSignatureOverride
    override fun webView(webView: WKWebView, didFailProvisionalNavigation: WKNavigation?, withError: NSError) {
        session.failed(withError.localizedDescription)
    }

    override fun webViewWebContentProcessDidTerminate(webView: WKWebView) {
        session.failed("WKWebView content process exited")
    }
}

private suspend fun WKWebView.evaluate(script: String): String? = suspendCancellableCoroutine { continuation ->
    evaluateJavaScript(script) { value, error ->
        if (continuation.isActive) {
            if (error == null) continuation.resume(value as? String)
            else continuation.resumeWithException(BrowserFailure(error.localizedDescription))
        }
    }
}

private const val VIEWPORT_WIDTH = 800.0
private const val VIEWPORT_HEIGHT = 600.0
