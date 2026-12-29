package it.skrape.browser

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Executable design for decision 0009. Keep the vocabulary private until an adapter implements it. */
class BrowserPlanContractTest {
    private val submit = Action(BrowserStep.Click("#submit"))
    private val clickOnly = BrowserCapabilities("Fixture", actions = setOf(BrowserAction.CLICK))
    private var executions = 0

    @Test
    fun unknownLegacySupportAllowsOldActionsButGrantsNoNewOperation() {
        val legacy = BrowserCapabilities("Custom browser")
        val error = assertFailsWith<Rejected> { runPlan(listOf(submit, Feature.TEXT), legacy) }
        assertEquals(1, error.index)
        assertEquals(0, executions)
        runPlan(listOf(submit), legacy)
        assertEquals(1, executions)
    }

    @Test
    fun anUnknownRemoteRevisionCannotGrantAnOptionalOutput() {
        val plan = listOf(submit, Feature.TEXT, Feature.JSON, Feature.PNG)
        val offered = setOf(Feature.TEXT.id, Feature.JSON.id, "output.png@2")
        val error = assertFailsWith<Rejected> { runPlan(plan, clickOnly, offered, trusted = true) }
        assertEquals(3, error.index)
        assertEquals("Unsupported operation at step 4", error.message)
        assertEquals(0, executions)
        runPlan(plan, clickOnly, offered + Feature.PNG.id, trusted = true)
        assertEquals(1, executions)
    }

    @Test
    fun interleavingConditionsPreservesTheOriginalIndexOfAnUnsupportedAction() {
        val plan = listOf(submit, Feature.TEXT, Action(BrowserStep.Fill("input", "private")))
        val error = assertFailsWith<Rejected> { runPlan(plan, clickOnly, setOf(Feature.TEXT.id)) }
        assertEquals(2, error.index)
        assertEquals("Unsupported operation at step 3", error.message)
        assertEquals(0, executions)
    }

    @Test
    fun declarativePlansCannotRunScriptsEvenWhenTheEngineCan() {
        val engine = BrowserCapabilities("Fixture", actions = BrowserAction.entries.toSet())
        for (operation in listOf(Feature.JSON, Action(BrowserStep.JavaScript("private")))) {
            val error = assertFailsWith<Rejected> {
                runPlan(listOf(submit, operation), engine, setOf(Feature.JSON.id))
            }
            assertEquals(1, error.index)
        }
        assertEquals(0, executions)
    }

    private sealed interface Operation
    private class Action(val step: BrowserStep) : Operation
    private enum class Feature(val id: String) : Operation {
        TEXT("condition.text@1"), JSON("result.json@1"), PNG("output.png@1"),
    }

    private class Rejected(val index: Int, cause: UnsupportedBrowserAction? = null) :
        UnsupportedOperationException("Unsupported operation at step ${index + 1}", cause)

    private fun runPlan(
        plan: List<Operation>,
        mode: BrowserCapabilities,
        offered: Set<String> = emptySet(),
        trusted: Boolean = false,
    ) {
        val actions = plan.mapIndexedNotNull { index, operation ->
            if (operation is Action) IndexedValue(index, operation.step) else null
        }
        val request = BrowserRequest("https://example.test/", actions.map { it.value })
        try {
            mode.validate(request)
        } catch (error: UnsupportedBrowserAction) {
            throw Rejected(actions[error.stepIndex].index, error)
        }

        plan.forEachIndexed { index, operation ->
            val allowed = when (operation) {
                is Action -> trusted || operation.step !is BrowserStep.JavaScript
                is Feature -> operation.id in offered && (trusted || operation != Feature.JSON)
            }
            if (!allowed) throw Rejected(index)
        }
        executions++
    }
}
