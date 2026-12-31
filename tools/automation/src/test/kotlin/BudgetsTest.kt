import com.fasterxml.jackson.core.JsonProcessingException
import com.fasterxml.jackson.databind.node.ObjectNode
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.File
import strikt.api.expectThat
import strikt.assertions.*

class BudgetsTest {
    private fun report(second: Int, p50: String = "1", p95: String = "1"): ObjectNode {
        val host = json.readTree(File("examples/browser-poc/browser-comparison-host.json")) as ObjectNode
        host.put("started", "2026-12-30T12:00:0${second}Z").put("revision", "candidate")
        (host["engines"]["dom"] as ObjectNode).put("sha256", "d".repeat(64))
        (host["artifactSha256"] as ObjectNode).put("cdp-2.0.0-SNAPSHOT.jar", "c".repeat(64))
            .put("async-jvm-2.0.0-SNAPSHOT.jar", "a".repeat(64))
        val report = json.createObjectNode().put("schema", 1).put("rounds", 30)
        report.putObject("workerStartupMs").put("dom", 1).put("chromium", 2).put("blood", 3)
        report.replace("host", host)
        val raw = report.putArray("raw")
        val summary = report.putArray("summary")
        for ((group, round) in schedule()) {
            val (phase, engine, case) = group
            val row = json.createObjectNode().put("phase", phase).put("engine", engine).put("case", case)
            val measured = group == Group("measured", "dom", "static")
            val low = if (measured) p50.toBigDecimal() else 1.toBigDecimal()
            val high = if (measured) p95.toBigDecimal() else 1.toBigDecimal()
            if (round <= 1) {
                val count = if (round == 0) 1 else 30
                summary.add(row.deepCopy().put("attempts", count).put("successes", count)
                    .put("failures", 0).put("timeouts", 0).put("unavailable", 0)
                    .put("expectedMisses", if (group.expected == "expected-missing") count else 0)
                    .put("expectedTimeouts", if (group.expected == "expected-timeout") count else 0)
                    .put("p50Ms", low).put("p95Ms", high))
            }
            raw.add(row.put("round", round).put("status", group.expected).put("cpuMs", second)
                .put("deadlineMs", if (group.expected == "pass") 5000 else 2000).put("elapsedMs", if (round <= 28) low else high))
        }
        return report
    }

    @Test
    fun signalsOnlyTwoStrictExceedancesOfTheSameMetric() {
        val over = report(2, "9.297", "24.200")
        expectThat(compare(report(1, "9.296", "24.199"), over)).isEmpty()
        expectThat(compare(report(1, "12", "12"), report(2, "1", "40"))).isEmpty()
        val findings = compare(report(1, "10", "25"), over)
        expectThat(findings.size).isEqualTo(2)
        expectThat(findings[0]).contains("WARNING dom/static p50")
        expectThat(findings[1]).contains("DIAGNOSTIC dom/static p95")
    }

    @Test
    fun rejectsDuplicateFieldsAndInvalidNumbers() {
        for (input in listOf("""{"raw":[{"status":"timeout","status":"pass"}]}""", """{"cpuMs": Infinity}""", """{"elapsedMs":NaN}""")) {
            assertThrows<JsonProcessingException> { json.readTree(input) }
        }
    }

    @Test
    fun rejectsIncompatibleRepeatedOrFailedReports() {
        val first = report(1)
        val next = report(2)
        assertThrows<IllegalArgumentException> { compare(first, first) }
        assertThrows<IllegalArgumentException> { compare(first, report(0)) }
        fun invalid(modify: (ObjectNode) -> Unit) {
            val other = next.deepCopy().also(modify)
            assertThrows<IllegalArgumentException> { compare(first, other) }
        }
        for (field in listOf("os", "jvm", "revision", "resourcePolicy", "started")) {
            invalid { (it["host"] as ObjectNode).put(field, "different") }
        }
        invalid { (it["host"]["engines"]["dom"] as ObjectNode).put("sha256", "f".repeat(64)) }
        for (index in listOf(0, 3, 63, next["raw"].size() - 1)) invalid { (it["raw"][index] as ObjectNode).put("status", "timeout") }
        invalid { (it["raw"].first { row -> row["case"].asText() == "missing-selector" } as ObjectNode).put("status", "pass") }
        for (key in listOf("raw", "summary")) invalid { it.withArray(key).remove(0) }
        invalid { it.put("schema", true) }
        invalid { it.putArray("workerStartupMs") }
        invalid { (it["raw"][0] as ObjectNode).put("round", false) }
        for (field in listOf("attempts", "failures", "p50Ms")) invalid { (it["summary"][0] as ObjectNode).put(field, true) }
        invalid { (it["summary"].last() as ObjectNode).put("p95Ms", 300) }
    }
}
