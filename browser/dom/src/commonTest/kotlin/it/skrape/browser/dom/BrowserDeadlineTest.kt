package it.skrape.browser.dom

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserTimeout
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.*
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource

class BrowserDeadlineTest {
    @Test
    fun lateWorkerFailureKeepsTheOriginalCauseButReportsTheBrowserTimeout() = runTest {
        val clock = TestTimeSource()
        val failure = BrowserFailure("Script failed")
        val expired = assertFailsWith<BrowserTimeout> {
            withBrowserDeadline(300.milliseconds, clock) {
                clock += 501.milliseconds
                throw failure
            }
        }
        assertEquals(failure.message, assertIs<BrowserFailure>(expired.cause).message)
    }

    @Test
    fun lateSuccessCannotEscapeAnExpiredDeadline() = runTest {
        val clock = TestTimeSource()
        assertFailsWith<BrowserTimeout> {
            withBrowserDeadline(300.milliseconds, clock) {
                clock += 300.milliseconds
                "late"
            }
        }
    }

    @Test
    fun preservesEarlyFailuresAndCallerCancellation() = runTest {
        val clock = TestTimeSource()
        val failure = BrowserFailure("Rejected")
        val cancelled = CancellationException("Caller stopped")
        val earlyFailure = assertFailsWith<BrowserFailure> {
            withBrowserDeadline(300.milliseconds, clock) { throw failure }
        }
        assertEquals(failure.message, earlyFailure.message)
        val cancellation = assertFailsWith<CancellationException> {
            withBrowserDeadline(300.milliseconds, clock) {
                clock += 500.milliseconds
                throw cancelled
            }
        }
        assertEquals(cancelled.message, cancellation.message)
    }
}
