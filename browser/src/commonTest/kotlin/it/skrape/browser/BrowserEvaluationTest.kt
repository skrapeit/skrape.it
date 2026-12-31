package it.skrape.browser

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class BrowserEvaluationTest {
    private val request = BrowserRequest("https://example.test/")

    @Test
    fun rejectsAnUnsupportedPredicateBeforeTheFirstAction() = runTest {
        val backend = TestEvaluator(setOf("result.json@1"))
        val plan = request.plan { click("#submit") }
        val error = assertFailsWith<UnsupportedBrowserOption> {
            backend.evaluate(plan, "privateExpression", waitUntil = "privatePredicate")
        }
        assertFalse("private" in error.message.orEmpty())
        assertEquals(0, backend.calls)
        val result = backend.evaluate(plan, "application.state")
        assertEquals(1, result.stepIndex)
        assertEquals("null", result.json)
        assertEquals("null", result.json)
        assertEquals(1, backend.calls)
    }

    @Test
    fun aLegacyScriptDoesNotAuthorizeEvaluation() = runTest {
        val backend = BrowserBackend { error("Unexpected navigation") }
        assertFailsWith<UnsupportedBrowserOption> { backend.evaluate(request.plan {}, "true") }
        val wrongVersion = TestEvaluator(setOf("result.json@2", "condition.predicate@1"))
        assertFailsWith<UnsupportedBrowserOption> { wrongVersion.evaluate(request.plan {}, "true") }
        assertEquals(0, wrongVersion.calls)
    }

    @Test
    fun boundsSourcesAndCountsThePredicateAndResult() = runTest {
        assertFailsWith<IllegalArgumentException> { BrowserExpression(" ") }
        assertFailsWith<IllegalArgumentException> { BrowserExpression("null", waitUntil = "") }
        assertFailsWith<IllegalArgumentException> { BrowserExpression("ü".repeat(8193)) }
        val backend = TestEvaluator(setOf("result.json@1", "condition.predicate@1"))
        val full = request.plan { repeat(63) { click("button") } }
        assertFailsWith<IllegalArgumentException> { backend.evaluate(full, "null", waitUntil = "true") }
        assertEquals(0, backend.calls)
        val result = backend.evaluate(request.plan {}, "null", waitUntil = "true")
        assertEquals(1, result.stepIndex)
        assertEquals(1, backend.calls)
    }

    @Test
    fun objectDescriptionsDoNotRevealScriptsOrValues() {
        val source = BrowserExpression("privateSource()", "privatePredicate()")
        val snapshot = BrowserSnapshot("<h1>private</h1>", request.url)
        val result = BrowserEvaluation(snapshot, "\"private\"", 0)
        assertFalse("private" in source.toString())
        assertFalse("private" in result.toString())
        assertFailsWith<IllegalArgumentException> { BrowserEvaluation(snapshot, "文".repeat(22000), 0) }
    }

    private class TestEvaluator(override val supportedEvaluations: Set<String>) : BrowserEvaluator {
        var calls = 0
        override val supportedConditions: Set<String> = emptySet()
        override fun capabilities(steps: List<BrowserStep>) = BrowserCapabilities("Test", setOf(BrowserAction.CLICK))
        override suspend fun render(request: BrowserRequest): BrowserSnapshot = error("Unexpected render")
        override suspend fun execute(plan: BrowserPlan): BrowserSnapshot = error("Unexpected execution")
        override suspend fun evaluate(plan: BrowserPlan, source: BrowserExpression): BrowserEvaluation {
            calls++
            return BrowserEvaluation(BrowserSnapshot("", plan.request.url), "null", source.resultIndex(plan))
        }
    }
}
