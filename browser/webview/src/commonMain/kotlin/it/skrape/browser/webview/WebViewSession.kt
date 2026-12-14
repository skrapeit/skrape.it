package it.skrape.browser.webview

import it.skrape.browser.BrowserAction
import it.skrape.browser.BrowserCapabilities
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.BrowserSupport
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.Navigation
import it.skrape.browser.NavigationCapabilities
import it.skrape.browser.validate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal fun webViewCapabilities(): BrowserCapabilities = BrowserCapabilities(
    backend = "WebView",
    actions = BrowserAction.entries.toSet() - BrowserAction.PRESS,
    navigation = NavigationCapabilities(BrowserSupport.CONDITIONAL),
)

@Suppress("InjectDispatcher")
internal suspend fun renderWithWebView(
    request: BrowserRequest,
    render: suspend (BrowserRequest) -> BrowserSnapshot,
): BrowserSnapshot {
    val input = request.copy(steps = request.steps.toList())
    input.validate()
    webViewCapabilities().validate(input.steps)
    return withTimeoutOrNull(input.timeoutMillis.toLong()) {
        withContext(Dispatchers.Main) { render(input) }
    } ?: throw BrowserTimeout("WebView exceeded ${input.timeoutMillis} ms")
}

internal class WebViewSession {
    private var ready = CompletableDeferred<Unit>()
    private var failure: BrowserFailure? = null
    var navigation: Navigation? = null

    fun started() {
        navigation = null
        if (ready.isCompleted && failure == null) ready = CompletableDeferred()
    }

    fun finished() {
        ready.complete(Unit)
    }

    fun failed(message: String) {
        val error = BrowserFailure(message)
        failure = error
        ready.completeExceptionally(error)
    }

    suspend fun awaitPage() {
        while (true) {
            val pending = ready
            pending.await()
            failure?.let { throw it }
            if (pending === ready) return
        }
    }

    fun withNavigation(snapshot: BrowserSnapshot): BrowserSnapshot = snapshot.copy(
        navigation = navigation?.takeIf {
            it.responseUrl?.substringBefore('#') == snapshot.url.substringBefore('#')
        },
    )
}
