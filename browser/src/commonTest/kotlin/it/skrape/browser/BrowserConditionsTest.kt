package it.skrape.browser

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs

class BrowserConditionsTest {
    private val request = BrowserRequest("https://example.test/")

    @Test
    fun planFreezesOptionsAndKeepsExistingActionsInOrder() = runTest {
        val headers = mutableMapOf("X-Example" to "one")
        request.headers = headers
        request.actions { click("#size") }
        val plan = request.plan {
            waitForText("#price", "new")
            waitForCount(".size", 0)
            waitForAttribute("#status", "data-loaded", "")
        }
        request.url = "https://changed.test/"
        headers.clear()
        plan.request.url = ""
        val backend = TestExecutor()
        assertEquals("https://example.test/", backend.render(plan).url)
        assertEquals("one", plan.request.headers["X-Example"])
        assertEquals(1, backend.executions)
        assertEquals(BrowserStep.Click("#size"), assertIs<BrowserOperation.Action>(plan.operations.first()).step)
        assertEquals(4, plan.operations.size)
    }

    @Test
    fun legacyBackendsCannotStartAPrefixIfALaterConditionIsUnsupported() = runTest {
        var renders = 0
        val backend = BrowserBackend { renders++; BrowserSnapshot("old", it.url) }
        val error = assertFailsWith<UnsupportedBrowserOperation> {
            backend.render(request.plan { click("#buy"); waitForText("#secret", "private") })
        }
        assertEquals(1, error.stepIndex)
        assertEquals(0, renders)
        assertFalse("private" in error.message.orEmpty())
        assertEquals("old", backend.render(request.plan { click("#buy") }).html)
        assertEquals(1, renders)
    }

    @Test
    fun preservesIndexesAcrossActionsAndRejectsUnknownRevisionsBeforeExecution() = runTest {
        val backend = TestExecutor()
        val unsupported = assertFailsWith<UnsupportedBrowserOperation> {
            backend.render(request.plan { waitForCount(".price", 1); fill("#secret", "private") })
        }
        assertEquals(1, unsupported.stepIndex)
        assertFailsWith<UnsupportedBrowserOperation> {
            backend.render(request.plan { click("#buy"); waitForVisible("main") })
        }
        assertFailsWith<UnsupportedBrowserOperation> {
            backend.render(BrowserPlan(request, listOf(object : BrowserOperation {})))
        }
        assertEquals(0, backend.executions)
    }

    @Test
    fun planExecutorsMustDeclareLegacyActionsExplicitly() = runTest {
        val backend = TestExecutor(actions = null)
        val denied = assertFailsWith<UnsupportedBrowserOperation> {
            backend.render(request.plan { waitForCount("p", 0); click("#submit") })
        }
        assertEquals(1, denied.stepIndex)
        assertEquals(0, backend.executions)
        backend.render(request.plan { waitForCount("p", 0) })
        assertEquals(1, backend.executions)
    }

    @Test
    fun boundsPayloadsAndRejectsVacuousPartialMatches() {
        request.plan { waitForText("p", ""); waitForCount("p", 0) }
        assertFailsWith<IllegalArgumentException> { request.plan { waitForText("#p", "", partial = true) } }
        assertFailsWith<IllegalArgumentException> { request.plan { waitForAttribute("p", " ", "x") } }
        assertFailsWith<IllegalArgumentException> { request.plan { waitForCount("p", -1) } }
        assertFailsWith<IllegalArgumentException> { request.plan { waitForHidden(" ") } }
        assertFailsWith<IllegalArgumentException> { request.plan { repeat(65) { click("p") } } }
        assertFailsWith<IllegalArgumentException> { request.plan { waitForText("p", "x".repeat(4096)) } }
    }

    private class TestExecutor(
        private val actions: Set<BrowserAction>? = setOf(BrowserAction.CLICK),
    ) : BrowserPlanExecutor {
        var executions = 0
        override val supportedConditions = setOf(
            "condition.text@1", "condition.count@1", "condition.attribute@1", "condition.visibility@2",
        )

        override fun capabilities(steps: List<BrowserStep>) =
            BrowserCapabilities("Test", actions, requestHeaders = true)

        override suspend fun render(request: BrowserRequest): BrowserSnapshot = error("Unexpected legacy call")

        override suspend fun execute(plan: BrowserPlan): BrowserSnapshot {
            executions++
            return BrowserSnapshot("new", plan.request.url)
        }
    }
}
