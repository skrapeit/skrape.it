package it.skrape.browserpoc

import it.skrape.browser.webview.WkWebViewBackend
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Entry point for the simulator host application that tests the detached WebView. */
fun runWkWebViewSmoke(report: (String) -> Unit) {
    val scope = MainScope()
    scope.launch {
        try {
            val backend = WkWebViewBackend()
            checkWebViewProxyRejection(backend)
            val page = checkFormFixture(backend)
            check(page.navigation?.status == 418)
            checkDetachedWebViewForm(backend)
            report("PASS: WKWebView ran JavaScript and submitted a form across navigation while detached")
        } catch (error: Exception) {
            report("FAIL: WKWebView " + error.message)
        } finally {
            scope.cancel()
        }
    }
}
