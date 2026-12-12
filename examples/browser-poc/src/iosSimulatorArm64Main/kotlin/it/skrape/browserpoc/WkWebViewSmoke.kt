package it.skrape.browserpoc

import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Entry point for the simulator host application used by this experiment. */
fun runWkWebViewSmoke(report: (String) -> Unit) {
    val scope = MainScope()
    scope.launch {
        try {
            val page = checkMobileFixture(WkWebViewBackend())
            check(page.navigation?.status == 418)
            report("PASS: WKWebView executed JavaScript and submitted mobile-javascript")
        } catch (error: Exception) {
            report("FAIL: WKWebView " + error.message)
        } finally {
            scope.cancel()
        }
    }
}
