import java.io.File
import java.math.RoundingMode

private val arms = listOf("DEFAULT", "COLD", "READY")
private data class Trial(val page: String, val width: Int, val jobs: Int, val arm: String)
private data class Sample(val round: Int, val trial: Trial)
private val trials = buildList {
    for (page in listOf("STATIC", "SCRIPT")) for (width in 1..2) for (factor in listOf(1, 4)) {
        for (arm in arms) add(Trial(page, width, width * factor, arm))
    }
}
private const val HEADER = "run,page,width,jobs,arm,bursts,passed,p50Ms,p95Ms,setupP50Ms,activeP50Ms,refillP50Ms," +
    "totalP50Ms,activePerSecond,totalPerSecond,queueP50Ms,queueP95Ms,waitForReadyP50Ms," +
    "launchP50Ms,idleP50Ms,idleChildren,idleChildKiB,idleTreeKiB,peakChildKiB,peakTreeKiB,samples,incomplete"

private fun groups(file: File): Map<Sample, List<Row>> {
    val lines = file.readLines()
    val keys = lines.first().split(',')
    require(keys.take(5) == listOf("round", "page", "width", "jobs", "arm") && keys.distinct() == keys)
    return lines.drop(1).map { line ->
        val values = line.split(',')
        require(values.size == keys.size)
        keys.zip(values).toMap().also { row ->
            for ((key, value) in row) {
                if (key !in setOf("page", "arm", "status") && value.isNotEmpty()) require(value.toLong() >= 0)
            }
        }
    }.groupBy {
        Sample(it.getValue("round").toInt(), Trial(it.getValue("page"), it.getValue("width").toInt(),
            it.getValue("jobs").toInt(), it.getValue("arm")))
    }
}

private fun Row.ns(key: String) = getValue(key).toLong()
private fun List<Row>.values(key: String) = mapNotNull { it.getValue(key).toLongOrNull() }
private fun List<Row>.rank(key: String, p: Int = 50): Long? {
    val values = values(key).sorted()
    return values.getOrNull((values.size * p + 99) / 100 - 1)
}

private class Samples {
    val bursts = mutableListOf<Row>()
    val requests = mutableListOf<Row>()
    val workers = mutableListOf<Row>()

    fun record(key: Sample, burst: Row, completed: List<Row>, timings: List<Row>) {
        val (_, width, jobs, arm) = key.trial
        require(burst["status"] == "pass" && burst.ns("remainingChildren") == 0L) { "Failed burst $key" }
        require(burst.ns("idleChildren") == if (arm == "READY") width.toLong() else 0L)
        val samples = burst.ns("samples")
        require(if (samples == 0L) burst["peakChildren"] == "" else burst.ns("peakChildren") <= width)
        require(burst.ns("incomplete") <= samples)
        val active = burst.ns("activeNs")
        require(burst.ns("setupNs") + active + burst.ns("refillNs") <= burst.ns("totalNs"))
        require(completed.size == jobs && completed.all { it.ns("completionNs") in 1..active })
        if (arm != "DEFAULT") {
            require(timings.size == jobs)
            for (row in timings) {
                require(row.ns("queueNs") >= 0 && row.ns("waitForReadyNs") >= 0 && row.ns("launchNs") > 0)
                require(row.ns("idleNs") >= 0 && (arm != "COLD" || row.ns("idleNs") == 0L))
            }
        }
        if (key.round > 0) {
            bursts.add(burst)
            requests.addAll(completed)
            workers.addAll(timings)
        }
    }

    fun columns(): List<Number?> {
        fun List<Row>.ms(key: String, p: Int = 50) = rank(key, p)?.div(1e6)
        fun throughput(key: String) = (requests.size * 1e9 / bursts.values(key).sum()).toBigDecimal().setScale(2, RoundingMode.HALF_EVEN)
        return listOf(
            bursts.size, requests.size, requests.ms("completionNs"), requests.ms("completionNs", 95),
            bursts.ms("setupNs"), bursts.ms("activeNs"), bursts.ms("refillNs"), bursts.ms("totalNs"),
            throughput("activeNs"), throughput("totalNs"), workers.ms("queueNs"), workers.ms("queueNs", 95),
            workers.ms("waitForReadyNs"), workers.ms("launchNs"), workers.ms("idleNs"),
            bursts.rank("idleChildren"), bursts.rank("idleChildKiB"), bursts.rank("idleTreeKiB"),
            bursts.values("peakChildKiB").maxOrNull(), bursts.values("peakTreeKiB").maxOrNull(),
            bursts.values("samples").sum(), bursts.values("incomplete").sum(),
        )
    }
}

internal fun workerSummary(rounds: Int, folders: List<File>): String = buildString {
    require(rounds in 6..60 step 6 && folders.isNotEmpty() && folders.map(File::getCanonicalFile).distinct().size == folders.size)
    val expected = (0..rounds).flatMap { r -> trials.map { Sample(r, it) } }.toSet()
    appendLine(HEADER)
    for ((index, folder) in folders.withIndex()) {
        val bursts = groups(folder.resolve("bursts.csv"))
        val requests = groups(folder.resolve("requests.csv"))
        val workers = groups(folder.resolve("workers.csv"))
        require(bursts.keys == expected && requests.keys == expected && workers.keys == expected.filter { it.trial.arm != "DEFAULT" }.toSet())
        val data = trials.associateWith { Samples() }
        for ((key, rows) in bursts) {
            data.getValue(key.trial).record(key, rows.single(), requests.getValue(key), workers[key].orEmpty())
        }
        val orders = bursts.keys.filter { it.round > 0 }.groupBy { it.trial.copy(arm = "") }
        for (keys in orders.values) {
            val counts = keys.groupBy { it.round }.values.groupingBy { group -> group.map { it.trial.arm } }.eachCount()
            require(counts.size == 6 && counts.values.all { it == rounds / 6 }) { "Unbalanced order" }
        }
        for ((trial, samples) in data) {
            append("${index + 1},${trial.page},${trial.width},${trial.jobs},${trial.arm},")
            appendLine(samples.columns().joinToString(",") { it?.toString().orEmpty() })
        }
    }
}

fun main(args: Array<String>) {
    print(workerSummary(args.first().toInt(), args.drop(1).map(::File)))
}
