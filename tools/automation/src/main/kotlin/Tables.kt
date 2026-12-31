import java.io.File
import java.math.RoundingMode
import java.time.Instant

internal const val ROUNDS = 30
internal val engines = listOf("dom", "chromium", "blood")
internal val cases = """
    static redirect-headers script-form module-fetch click enter missing-selector
    todo-backbone todo-emberjs todo-javascript-es5 todo-javascript-es6 todo-jquery
    todo-preact todo-react todo-react-redux todo-angular todo-lit todo-svelte todo-vue todo-web-components
""".trim().split(Regex("""\s+"""))

private val runFields = """
    series engine workerStartupMs firstRenderMs firstStatus warmupPasses warmupFailures
    measuredPasses measuredFailures expectedTimeouts expectedMisses timeouts unavailable
    todoAttempts todoSuccesses todoP50Ms todoP95Ms samples incompleteSamples startedUtc reportSha256
""".trim().split(Regex("""\s+"""))

internal fun outcome(engine: String, case: String) = when {
    case != "missing-selector" -> "pass"
    engine == "dom" -> "expected-missing"
    else -> "expected-timeout"
}

internal fun series(count: Int): List<String> {
    require(count in 5..27) { "Unexpected series count $count" }
    return listOf("ready") + ('A'..'Z').take(count - 1).map { "repeat$it" }
}

internal fun caseFields(names: List<String>) = buildList {
    addAll(listOf("engine", "case", "expected", "trialsPerSeries"))
    for (field in listOf("Passed", "P50Ms", "P95Ms", "Timeouts", "Unavailable", "MedianCpuMs", "PeakRssKiB", "PeakThreads")) {
        addAll(names.map { it + field })
        if (field == "P50Ms" || field == "P95Ms") add(field.take(3).lowercase() + "SpreadPct")
    }
}

internal typealias Row = Map<String, String>
private fun Row.number(key: String) = getValue(key).toDouble().also { require(it.isFinite()) }

internal class ComparisonTables(directory: File = File("examples/browser-poc")) {
    private val runs = directory.resolve("browser-comparison-runs.csv")
    private val comparisons = directory.resolve("browser-comparison.csv")

    // Generated CSV contains only identifiers, timestamps and numbers. No free text.
    private fun rows(file: File, fields: List<String>, first: List<String>, second: List<String>): List<Row> {
        val remaining = first.flatMap { one -> second.map { two -> one to two } }.toMutableSet()
        val lines = file.readLines()
        require(lines.firstOrNull()?.split(',') == fields) { "$file has unexpected column names" }
        val table = lines.drop(1).mapIndexed { index, line ->
            val values = line.split(',')
            require(values.size == fields.size && remaining.remove(values[0] to values[1])) {
                "$file line ${index + 2} has an unknown or duplicate row or invalid column count"
            }
            fields.zip(values).toMap()
        }
        require(remaining.isEmpty()) { "$file missing rows $remaining" }
        return table
    }

    fun check(): List<Row> {
        if (!runs.exists() && !comparisons.exists()) return emptyList()
        val names = if (!runs.exists()) listOf("ready", "repeatA", "repeatB") else {
            val header = comparisons.bufferedReader().use { it.readLine() }.orEmpty()
            series(header.split(',').count { it.endsWith("Passed") })
        }
        if (runs.exists()) checkRuns(names)
        return rows(comparisons, caseFields(names), engines, cases).onEach { row ->
            require(row["expected"] == outcome(row.getValue("engine"), row.getValue("case")) && row["trialsPerSeries"] == "$ROUNDS")
            for (name in names) {
                require(row[name + "Passed"] == "$ROUNDS" && row[name + "Timeouts"] == "0" && row[name + "Unavailable"] == "0") {
                    "Unexpected outcome in $name for ${row["engine"]}/${row["case"]}"
                }
                val p50 = row.number(name + "P50Ms")
                require(p50 > 0 && p50 <= row.number(name + "P95Ms"))
                require(row.number(name + "MedianCpuMs") >= 0)
                require(row.getValue(name + "PeakRssKiB").toLong() > 0 && row.getValue(name + "PeakThreads").toInt() > 0)
            }
            for (metric in listOf("P50", "P95")) {
                val values = names.map { row.number("$it${metric}Ms") }
                val spread = (values.max() / values.min() - 1) * 100
                require(spread.toBigDecimal().setScale(4, RoundingMode.HALF_EVEN).toDouble() == row.number(metric.lowercase() + "SpreadPct"))
            }
        }
    }

    private fun checkRuns(names: List<String>) {
        val identities = mutableMapOf<String, Pair<String, String>>()
        val todo = ROUNDS * cases.count { it.startsWith("todo-") }
        for (row in rows(runs, runFields, names, engines)) {
            val dom = row["engine"] == "dom"
            val expected = mapOf(
                "warmupPasses" to cases.size, "warmupFailures" to 0, "measuredPasses" to ROUNDS * cases.size,
                "measuredFailures" to 0, "expectedTimeouts" to if (dom) 0 else ROUNDS, "expectedMisses" to if (dom) ROUNDS else 0,
                "timeouts" to 0, "unavailable" to 0, "todoAttempts" to todo, "todoSuccesses" to todo,
            )
            for ((key, count) in expected) require(row[key] == "$count") { "Wrong $key in ${row["series"]}" }
            require(row["firstStatus"] == "pass" && row.number("firstRenderMs") > 0 && row.number("workerStartupMs") > 0)
            require(row.number("todoP50Ms") > 0 && row.number("todoP50Ms") <= row.number("todoP95Ms"))
            require(row.getValue("incompleteSamples").toInt() in 0..row.getValue("samples").toInt())
            val start = row.getValue("startedUtc")
            val digest = row.getValue("reportSha256")
            require(start.endsWith("Z") && runCatching { Instant.parse(start) }.isSuccess && digest.matches(Regex("[a-f0-9]{64}")))
            require(identities.getOrPut(row.getValue("series")) { start to digest } == start to digest) { "Inconsistent report identity" }
        }
        require(identities.values.map { it.second }.distinct().size == names.size) { "Reused report" }
    }
}
