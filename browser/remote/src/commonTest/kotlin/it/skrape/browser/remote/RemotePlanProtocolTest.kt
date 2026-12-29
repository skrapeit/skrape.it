package it.skrape.browser.remote

import it.skrape.browser.BrowserCondition
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.UnsupportedBrowserOperation
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource

class RemotePlanProtocolTest {
    @Test
    fun refusesUnboundedMalformedOrUnrelatedResults() {
        val plan = decodePlan(envelope(""))
        fun result(json: String, index: Int = 0) = planEnvelope(
            """{"version":3,"url":"https://shop.test/","html":"",
                "result":{"index":$index,"json":${JsonPrimitive(json)}}}""",
        ).decodeResult(plan.operations.size)
        assertEquals("null", result("null").json)
        val spaced = """{ "note": "\u003a" }"""
        assertEquals(spaced, result(spaced).json)
        assertFailsWith<IllegalArgumentException> { result("null", index = 1) }
        val nested = "[".repeat(16) + "0" + "]".repeat(16)
        assertEquals(nested, result(nested).json)
        assertFailsWith<IllegalArgumentException> { result("null", index = 2) }
        assertFailsWith<IllegalArgumentException> { result("[$nested]") }
        assertFailsWith<IllegalArgumentException> { result("""{"a":1,"a":2}""") }
        assertFailsWith<IllegalArgumentException> { result("not-json") }
        assertFailsWith<IllegalArgumentException> { result("\"" + "ü".repeat(32768) + "\"") }
    }

    @Test
    fun sendsOnlyTheBudgetRemainingAfterLookup() {
        val clock = TestTimeSource()
        val budget = PlanBudget(500.milliseconds, clock.markNow())
        val plan = decodePlan(envelope("""{"type":"condition.count@1","selector":"li","count":0}"""))
        clock += 175.milliseconds
        val body = plan.encodePlan(budget.remaining(), MAX_REQUEST_BYTES)
        assertEquals(325.milliseconds, decodePlan(body).request.timeout)
        clock += 325.milliseconds
        assertFailsWith<BrowserTimeout> { budget.remaining() }
    }

    @Test
    fun requiresTypedValuesAndExactOperationShapes() {
        val valid = """{"type":"condition.visibility@1","selector":"#status","visible":false}"""
        val plan = decodePlan(envelope(valid))
        val operation = assertIs<BrowserCondition.Visibility>(plan.operations.single())
        assertEquals(false, operation.visible)
        for (invalid in listOf(
            valid.replace("false", "\"false\""),
            valid.replace("false", "null"),
            """{"type":"condition.count@1","selector":"li","count":"0"}""",
            """{"type":"condition.count@1","selector":"li","count":-1}""",
            """{"type":"condition.text@1","selector":"li","value":"","partial":true}""",
            """{"type":"condition.attribute@1","selector":"li","value":"","partial":false}""",
        )) {
            assertEquals(0, assertFailsWith<InvalidPlanOperation> { decodePlan(envelope(invalid)) }.index)
        }
    }

    @Test
    fun rejectsDuplicateFieldsEvenWhenTheNameWasEscaped() {
        val input = envelope("""{"type":"action.click@1","selector":"#first","\u0073elector":"#second"}""")
        assertFailsWith<IllegalArgumentException> { decodePlan(input) }
        assertFailsWith<IllegalArgumentException> { decodePlan(envelope("").replace("500", "\"500\"")) }
    }

    @Test
    fun rejectsUnrecognisedOperationsBeforeBuildingAPlan() {
        val click = """{"type":"action.click@1","selector":"#send"}"""
        for (operation in listOf(
            """{"type":"condition.text@2","selector":"#result","value":"private","partial":false}""",
            """{"type":"action.press@1","key":"private"}""",
        )) {
            val error = assertFailsWith<UnsupportedBrowserOperation> { decodePlan(envelope("$click,$operation")) }
            assertEquals(1, error.stepIndex)
        }
    }

    private fun envelope(operations: String) = """
        {"version":3,"url":"https://example.test/","timeoutMillis":500,"operations":[$operations]}
    """.trimIndent()
}
