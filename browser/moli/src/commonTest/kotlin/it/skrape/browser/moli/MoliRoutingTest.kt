package it.skrape.browser.moli

import it.skrape.browser.BrowserStep
import it.skrape.browser.Key
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MoliRoutingTest {
    private val ready = BrowserStep.WaitFor("#ready")
    private val script = BrowserStep.JavaScript("await Promise.resolve()")

    @Test
    fun renderAcceptsAnOptionalWaitBeforeAnOptionalScript() {
        for (steps in listOf(emptyList(), listOf(ready), listOf(script), listOf(ready, script))) {
            assertTrue(steps.usesFetch())
        }
    }

    @Test
    fun preserveOrderAndRepeatedStepsWithASingleCdpSession() {
        for (steps in listOf(
            listOf(script, ready),
            listOf(ready, ready),
            listOf(script, script),
            listOf(ready, script, ready),
            listOf(BrowserStep.Fill("input", "Kotlin")),
            listOf(BrowserStep.Click("button")),
            listOf(BrowserStep.Press(Key.Enter)),
        )) {
            assertFalse(steps.usesFetch())
        }
    }
}
