import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.node.ObjectNode
import java.io.File
import java.math.BigDecimal
import java.time.Instant

internal data class Group(val phase: String, val engine: String, val case: String) {
    val expected = outcome(engine, case)
}

internal fun schedule() = buildList {
    fun round(phase: String, number: Int, inputs: List<String>) {
        for ((index, case) in inputs.withIndex()) {
            for (position in engines.indices) {
                val engine = engines[(number + index + position) % engines.size]
                add(Group(phase, engine, case) to number)
            }
        }
    }
    round("first-render", 0, cases.take(1))
    round("warmup", 0, cases)
    for (number in 1..ROUNDS) round("measured", number, cases)
}

private fun JsonNode.count(key: String, expected: Int) {
    require(path(key).isIntegralNumber && path(key).bigIntegerValue() == expected.toBigInteger()) { "Wrong $key" }
}

private fun JsonNode.group() = Group(required("phase").asText(), required("engine").asText(), required("case").asText())

private enum class Metric(val rank: Int, val percentage: String, val floor: Int, val level: String) {
    P50(15, "0.10", 5, "WARNING"),
    P95(29, "0.20", 10, "DIAGNOSTIC"),
}

private fun observations(report: JsonNode): Map<Pair<Group, Metric>, BigDecimal> {
    report.count("schema", 1)
    report.count("rounds", ROUNDS)
    val startup = report.required("workerStartupMs")
    require(startup.properties().map { it.key }.toSet() == engines.toSet() && startup.all { it.isIntegralNumber && it.longValue() > 0 })
    val times = mutableMapOf<Group, MutableList<BigDecimal>>()
    val schedule = schedule()
    val raw = report.required("raw")
    require(raw.isArray && raw.size() == schedule.size)
    for ((index, sample) in raw.withIndex()) {
        val (group, number) = schedule[index]
        require(sample.group() == group && sample.path("status").textValue() == group.expected) { "Expected $group" }
        sample.count("round", number)
        sample.count("deadlineMs", if (group.expected == "pass") 5000 else 2000)
        val time = sample.path("elapsedMs")
        require(time.isNumber && time.decimalValue().signum() > 0)
        times.getOrPut(group) { mutableListOf() }.add(time.decimalValue())
    }
    return buildMap {
        require(report.path("summary").isArray)
        for (row in report.required("summary")) {
            val group = row.group()
            val sorted = requireNotNull(times.remove(group)) { "Unexpected summary $group" }.sorted()
            for (key in listOf("attempts", "successes")) row.count(key, sorted.size)
            for (key in listOf("failures", "unavailable", "timeouts")) row.count(key, 0)
            row.count("expectedMisses", if (group.expected == "expected-missing") sorted.size else 0)
            row.count("expectedTimeouts", if (group.expected == "expected-timeout") sorted.size else 0)
            for (metric in Metric.entries) {
                val elapsed = sorted[if (group.phase == "measured") metric.rank - 1 else 0]
                val reported = row.path(metric.name.lowercase() + "Ms")
                require(reported.isNumber && reported.decimalValue().compareTo(elapsed) == 0) { "Inconsistent $metric for $group" }
                if (group.phase == "measured" && group.expected == "pass") put(group to metric, elapsed)
            }
        }
        require(times.isEmpty()) { "Missing summaries" }
    }
}

private fun identity(report: JsonNode): Pair<Instant, List<String>> {
    val host = report.required("host").deepCopy<ObjectNode>()
    val start = host.remove("started").asText()
    require(start.matches(Regex("""\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d(?:\.\d{1,9})?Z""")))
    val revision = requireNotNull(host.remove("revision").textValue())
    require(revision.isNotBlank())
    val artifacts = host.required("artifactSha256") as ObjectNode
    val digests = listOf(
        artifacts.remove("cdp-2.0.0-SNAPSHOT.jar"),
        artifacts.remove("async-jvm-2.0.0-SNAPSHOT.jar"),
        (host["engines"]["dom"] as ObjectNode).remove("sha256"),
    ).map { requireNotNull(it?.textValue()) }
    require(digests.all { it.matches(Regex("[a-f0-9]{64}")) })
    require(host == json.readTree(File("examples/browser-poc/browser-comparison-host.json"))) {
        "Host differs from Linux ARM64 reference"
    }
    return Instant.parse(start) to (digests + revision)
}

internal fun compare(first: JsonNode, second: JsonNode): List<String> {
    val (start, candidate) = identity(first)
    val (end, other) = identity(second)
    require(start < end && first["raw"] != second["raw"]) { "Supply distinct runs in chronological order" }
    require(candidate == other) { "Candidate revision or artifacts differ" }
    val before = observations(first)
    val after = observations(second)
    // Later measurements must not move the seven-series reference.
    val reference = series(7)
    val rows = ComparisonTables().check()
    require(rows.isNotEmpty())
    return buildList {
        for (row in rows.filter { it["expected"] == "pass" }) {
            val group = Group("measured", row.getValue("engine"), row.getValue("case"))
            for (metric in Metric.entries) {
                val median = reference.map { row.getValue("$it${metric.name}Ms").toBigDecimal() }.sorted()[3]
                val limit = median + maxOf(median * metric.percentage.toBigDecimal(), metric.floor.toBigDecimal())
                val a = before.getValue(group to metric)
                val b = after.getValue(group to metric)
                if (minOf(a, b) > limit) {
                    add("${metric.level} ${group.engine}/${group.case} ${metric.name.lowercase()} · $a and $b ms exceed $limit ms (reference $median ms)")
                }
            }
        }
    }
}

fun main() {
    val findings = compare(json.readTree(File(env("FIRST"))), json.readTree(File(env("SECOND"))))
    findings.forEach(::println)
    println("${findings.size} confirmed timing signals. Timings are advisory.")
}
