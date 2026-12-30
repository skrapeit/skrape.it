package it.skrape.browser.dom

import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.isTrue

internal class WorkerTrialTest {
    @Test
    fun aStalledReadinessCheckIsBoundedEvenBetweenNavigations() = runTest {
        var exited = false
        val trial = WorkerTrial(ScriptRenderer { _, _, _, _ -> error("unexpected document") }) {
            try {
                awaitCancellation()
            } finally {
                exited = true
            }
        }
        val timedOut = try {
            trial.awaitIdle()
            false
        } catch (_: TimeoutCancellationException) {
            true
        }
        expectThat(timedOut).isTrue()
        expectThat(exited).isTrue()
    }
}
