package it.skrape.browser.webview

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.BrowserStep
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.Key
import it.skrape.browser.Navigation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode.SAME_THREAD

@Execution(SAME_THREAD)
class WebViewContractTest {
    @Test
    fun navigationBelongsToTheDocumentThatWasActuallyRendered() = runTest {
        val tracker = WebViewSession()
        val start = BrowserSnapshot("<h1>Start</h1>", "https://example.test/start")
        val result = BrowserSnapshot("<h1>Result</h1>", "https://example.test/result")
        tracker.navigation = Navigation(status = 418, responseUrl = start.url)
        tracker.finished()
        tracker.awaitPage()
        assertEquals(418, tracker.withNavigation(start).navigation?.status)
        assertNull(tracker.withNavigation(result).navigation)
        tracker.started()
        tracker.navigation = Navigation(status = 400, responseUrl = result.url)
        tracker.finished()
        tracker.awaitPage()
        assertEquals(400, tracker.withNavigation(result).navigation?.status)
        tracker.failed("WebView renderer exited")
        assertFailsWith<BrowserFailure> { tracker.awaitPage() }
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
        assertTrue(calls[2].contains("Kotlin"))
        assertTrue(calls[3].contains("Updated"))
        assertTrue(calls[4].contains("element.click()"))
        assertEquals(BrowserSnapshot("<title>Updated</title>", "https://example.test/"), result)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun accountsForTheDeadlineAndRejectsUnsupportedActionsBeforeLoading() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val request = BrowserRequest("https://example.test/", timeoutMillis = 100)
            assertFailsWith<BrowserTimeout> {
                renderWithWebView(request) {
                    delay(1_000)
                    error("The browser operation exceeded the deadline")
                }
            }
            request.actions { press(Key.Enter) }
            assertFailsWith<UnsupportedOperationException> {
                renderWithWebView(request) { error("The WebView was started") }
            }
        } finally {
            Dispatchers.resetMain()
        }
    }
}

private const val PAGE_JSON = """{"url":"https://example.test/","html":"<title>Updated</title>"}"""
