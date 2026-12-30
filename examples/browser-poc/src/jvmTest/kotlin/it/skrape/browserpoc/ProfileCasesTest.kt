package it.skrape.browserpoc

import it.skrape.browser.BrowserSnapshot
import kotlinx.serialization.json.*
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.isEqualTo

class ProfileCasesTest {
    @Test
    fun `only dom runs the instrumented cases and both orders get the same price assertion`() {
        val origin = "http://127.0.0.1"
        for (mode in listOf("profile", "profile-loss")) {
            expectThat(benchmarkEngines(mode, "chrome", "blood")).isEqualTo(listOf("dom"))
        }
        val pair = offerCases(origin)
        expectThat(rotated(pair, 1).map { it.name }).isEqualTo(listOf("offer-skip", "offer-all"))
        expectThat(rotated(pair, 2)).isEqualTo(pair)
        val cases = pair + lossCases(origin)
        expectThat(cases.map { it.name }.toSet().size).isEqualTo(4)
        for (case in cases) {
            case.verify(BrowserSnapshot("<b id='price'>499</b>", origin))
            expectThrows<IllegalStateException> {
                case.verify(BrowserSnapshot("<b id='price'>pending</b>", origin))
            }
        }
    }

    @Test
    fun `losses do not improve the time or size percentiles`() {
        fun attempt(status: String, value: Int) = buildJsonObject {
            put("phase", "measured")
            put("case", "offer-skip")
            put("engine", "dom")
            put("status", status)
            put("elapsedMs", value)
            putJsonObject("profile") { put("responseBodyBytes", value) }
        }
        val summary = summarize(listOf(attempt("failure", 1), attempt("pass", 20), attempt("pass", 30)))
            .single().jsonObject
        expectThat(summary["profileSamples"]).isEqualTo(JsonPrimitive(2))
        expectThat(summary["failures"]).isEqualTo(JsonPrimitive(1))
        expectThat(summary["p50Ms"]).isEqualTo(JsonPrimitive(20.0))
        val sizes = summary.getValue("profile").jsonObject.getValue("responseBodyBytes").jsonObject
        expectThat(sizes["p50"]).isEqualTo(JsonPrimitive(20.0))
        expectThat(sizes["p95"]).isEqualTo(JsonPrimitive(30.0))
        val loss = summarize(listOf(attempt("failure", 1))).single().jsonObject
        expectThat(loss["profileSamples"]).isEqualTo(JsonPrimitive(0))
        expectThat(loss.getValue("profile").jsonObject.size).isEqualTo(0)
    }
}
