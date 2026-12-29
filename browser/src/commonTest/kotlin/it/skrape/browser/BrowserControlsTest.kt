package it.skrape.browser

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class BrowserControlsTest {
    private val request = BrowserRequest("https://example.test/")

    @Test
    fun keepsControlsBetweenExistingActionsAndConditions() = runTest {
        val plan = request.plan {
            waitFor("form")
            select(selector = "#size", value = "")
            check("#delivery")
            uncheck("#pickup")
            scrollTo("#next")
            hover("#menu")
            waitForText("#price", "499")
        }
        val controls = plan.operations.filterIsInstance<BrowserControl>()
        assertEquals(
            listOf("control.select@1", "control.check@1", "control.uncheck@1", "control.scrollTo@1", "control.hover@1"),
            controls.map { it.capability },
        )
        assertEquals("", assertIs<BrowserControl.Select>(controls.first()).value)
        assertEquals(listOf(BrowserStep.WaitFor("form")), plan.actionRequest().steps)
        val backend = ControlExecutor(controls.map { it.capability }.toSet())
        backend.render(plan)
        assertEquals(listOf(plan), backend.executed)
    }

    @Test
    fun aMissingControlCapabilityRejectsTheEntirePlanWithoutExposingItsInput() = runTest {
        val backend = ControlExecutor(setOf("control.check@1", "control.uncheck@2"))
        val plan = request.plan { click("#go"); check("#delivery"); uncheck("#private") }
        val failure = assertFailsWith<UnsupportedBrowserOperation> { backend.render(plan) }
        assertEquals(2, failure.stepIndex)
        assertEquals("Unsupported browser operation at step 3 (control.uncheck@1)", failure.message)
        assertEquals(emptyList(), backend.executed)
        val old = BrowserBackend { error("must not execute an action prefix") }
        val rejected = assertFailsWith<UnsupportedBrowserOperation> {
            old.render(request.plan { click("#submit"); select("#private", "secret") })
        }
        assertEquals("Unsupported browser operation at step 2 (control.select@1)", rejected.message)
    }

    @Test
    fun boundsSelectorsAndValuesAtConstruction() {
        assertFailsWith<IllegalArgumentException> { request.plan { hover(" ") } }
        assertFailsWith<IllegalArgumentException> { request.plan { check("a".repeat(1025)) } }
        assertFailsWith<IllegalArgumentException> { request.plan { select("select", "a".repeat(1025)) } }
    }

    private class ControlExecutor(override val supportedControls: Set<String>) : BrowserControlExecutor {
        val executed = mutableListOf<BrowserPlan>()
        override val supportedConditions = setOf("condition.text@1")
        override fun capabilities(steps: List<BrowserStep>) =
            BrowserCapabilities("test", setOf(BrowserAction.CLICK, BrowserAction.WAIT_FOR))

        override suspend fun render(request: BrowserRequest): BrowserSnapshot = error("Unexpected legacy render")

        override suspend fun execute(plan: BrowserPlan): BrowserSnapshot {
            executed += plan
            return BrowserSnapshot("ready", plan.request.url)
        }
    }
}
