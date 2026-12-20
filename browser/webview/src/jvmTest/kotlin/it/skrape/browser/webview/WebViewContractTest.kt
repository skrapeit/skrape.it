package it.skrape.browser.webview

import it.skrape.browser.BrowserAction
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.BrowserStep
import it.skrape.browser.BrowserSupport
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.Key
import it.skrape.browser.Navigation
import it.skrape.browser.NavigationCapabilities
import it.skrape.browser.UnsupportedBrowserAction
import it.skrape.browser.UnsupportedBrowserOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.Test
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode.SAME_THREAD
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.contains
import strikt.assertions.isA
import strikt.assertions.isEqualTo
import strikt.assertions.isFailure
import strikt.assertions.isNull
import kotlin.time.Duration.Companion.milliseconds

@Execution(SAME_THREAD)
class WebViewContractTest {
    @Test
    fun rejectsNetworkOptionsBeforeCreatingTheWebView() = runTest {
        val request = BrowserRequest("https://example.test/")
        for (input in listOf(
            request.copy().apply { proxy = "http://localhost:8080" },
            request.copy().apply { proxy = "socks5://localhost:1080" },
            request.copy(proxyProfile = "residential-de"),
            request.copy(headers = mapOf("X-Site" to "value")),
        )) {
            val result = runCatching { renderWithWebView(input) { error("The WebView was started") } }
            expectThat(result).isFailure().isA<UnsupportedBrowserOption>()
        }
    }

    @Test
    fun navigationBelongsToTheDocumentThatWasActuallyRendered() = runTest {
        val tracker = WebViewSession()
        val start = BrowserSnapshot("<h1>Start</h1>", "https://example.test/start")
        val result = BrowserSnapshot("<h1>Result</h1>", "https://example.test/result")
        tracker.navigation = Navigation(status = 418, responseUrl = start.url)
        tracker.finished()
        tracker.awaitPage()
        expectThat(tracker.withNavigation(start).navigation?.status).isEqualTo(418)
        expectThat(tracker.withNavigation(result).navigation).isNull()
        tracker.started()
        tracker.navigation = Navigation(status = 400, responseUrl = result.url)
        tracker.finished()
        tracker.awaitPage()
        expectThat(tracker.withNavigation(result).navigation?.status).isEqualTo(400)
        tracker.failed("WebView renderer exited")
        expectThat(runCatching { tracker.awaitPage() }).isFailure().isA<BrowserFailure>()
    }

    @Test
    fun navigationStartingBeforeTheWaiterResumesInvalidatesThePreviousPage() = runTest {
        val tracker = WebViewSession()
        val pending = async { tracker.awaitPage() }
        testScheduler.runCurrent()
        tracker.finished()
        tracker.started()
        testScheduler.runCurrent()
        expectThat(pending.isCompleted).isEqualTo(false)
        tracker.finished()
        pending.await()
    }

    @Test
    fun missingScriptResultsFailAtTheCurrentActionOrSnapshot() = runTest {
        for (steps in listOf(emptyList(), listOf(BrowserStep.Click("a")), listOf(BrowserStep.JavaScript("run()")))) {
            val replies = ArrayDeque(listOf(null, PAGE_JSON))
            expectThrows<BrowserFailure> { renderDom(steps) { replies.removeFirst() } }
        }
    }

    @Test
    fun appliesDomActionsInOrderAndReadsTheFinalSnapshot() = runTest {
        val calls = mutableListOf<String>()
        val replies = ArrayDeque(listOf("waiting", "ok", "ok", "ok", "ok", PAGE_JSON))
        val steps = listOf(
            BrowserStep.WaitFor("#ready"),
            BrowserStep.Fill("input", "Kotlin"),
            BrowserStep.JavaScript("document.title = 'Updated'"),
            BrowserStep.Click("button"),
        )
        val result = renderDom(steps) {
            calls.add(it)
            replies.removeFirst()
        }
        expectThat(calls[2]).contains("Kotlin")
        expectThat(calls[3]).contains("Updated")
        expectThat(calls[4]).contains("element.click()")
        expectThat(result).isEqualTo(BrowserSnapshot("<title>Updated</title>", "https://example.test/"))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun accountsForTheDeadlineAndRejectsUnsupportedActionsBeforeLoading() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val request = BrowserRequest("https://example.test/", timeout = 100.milliseconds)
            val timedOut = runCatching {
                renderWithWebView(request) {
                    delay(1_000)
                    error("The browser operation exceeded the deadline")
                }
            }
            expectThat(timedOut).isFailure().isA<BrowserTimeout>()

            expectThat(webViewCapabilities().navigation)
                .isEqualTo(NavigationCapabilities(BrowserSupport.CONDITIONAL))
            expectThat(webViewCapabilities().actions).isEqualTo(BrowserAction.entries.toSet() - BrowserAction.PRESS)
            request.actions { press(Key.Enter) }
            val unsupported = runCatching {
                renderWithWebView(request) { error("The WebView was started") }
            }
            expectThat(unsupported).isFailure().isA<UnsupportedBrowserAction>()
        } finally {
            Dispatchers.resetMain()
        }
    }
}

private const val PAGE_JSON = """{"url":"https://example.test/","html":"<title>Updated</title>"}"""
