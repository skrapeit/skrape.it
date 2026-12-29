package it.skrape.browser.dom

import it.skrape.browser.BrowserRequest
import it.skrape.browser.htmlDocument
import kotlinx.coroutines.*
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

private const val ORDERS = 6
private const val MAX_ROUNDS = 60
private const val BURST_MULTIPLIER = 4
private const val SAMPLE_MS = 5L

private enum class Arm { DEFAULT, COLD, READY }
private enum class Page { STATIC, SCRIPT }

private val orders = Arm.entries.flatMap { first ->
    val rest = Arm.entries - first
    listOf(listOf(first) + rest, listOf(first) + rest.reversed())
}

/** Standalone test JVM. Write completed bursts before propagating any incorrect result or failure. */
internal suspend fun main(args: Array<String>) {
    require(args.size == 2) { "Usage: WorkerBenchmarkKt <rounds> <new directory>" }
    val rounds = args.first().toInt()
    require(rounds in ORDERS..MAX_ROUNDS && rounds % ORDERS == 0)
    val directory = File(args.last())
    require(directory.mkdir()) { "Use a fresh output directory" }
    val reports = Reports(directory)
    // Round zero warms the adapter and extracts the verified binary. Retain it outside measured results.
    for (round in 0..rounds) {
        for (page in Page.entries) {
            for (width in 1..2) {
                reports.compare(round, page, width)
            }
        }
    }
}

private class Reports(directory: File) {
    private val bursts = directory.resolve("bursts.csv")
    private val requests = directory.resolve("requests.csv")
    private val workers = directory.resolve("workers.csv")

    init {
        val key = "round,page,width,jobs,arm"
        bursts.writeText(
            "$key,status,setupNs,activeNs,refillNs,totalNs,idleChildren,idleChildKiB,idleTreeKiB," +
                "peakChildren,peakChildKiB,peakTreeKiB,samples,incomplete,remainingChildren\n",
        )
        requests.writeText("$key,completionNs\n")
        workers.writeText("$key,queueNs,waitForReadyNs,launchNs,idleNs\n")
    }

    suspend fun compare(round: Int, page: Page, width: Int) {
        for (factor in listOf(1, BURST_MULTIPLIER)) {
            val order = orders[(round + page.ordinal + width + factor) % ORDERS]
            for (arm in order) record(round, Burst(page, width, width * factor, arm))
        }
    }

    private suspend fun record(round: Int, trial: Burst) {
        val key = "$round,${trial.key}"
        try {
            withTimeout(20.seconds) { trial.run() }
            bursts.appendText("$key,pass,${trial.summary()}\n")
            for (value in trial.completions) requests.appendText("$key,${value.inWholeNanoseconds}\n")
            for (timing in trial.timings) {
                val fields = listOf(timing.queue, timing.waitForReady, timing.launch, timing.idle)
                workers.appendText("$key," + fields.joinToString(",") { it.inWholeNanoseconds.toString() } + "\n")
            }
        } catch (failure: Exception) {
            bursts.appendText("$key,failed-${failure.javaClass.simpleName}" + ",".repeat(13) + "\n")
            throw failure
        }
    }
}

private class Burst(
    private val page: Page,
    private val width: Int,
    private val jobs: Int,
    private val arm: Arm,
) {
    val key = "$page,$width,$jobs,$arm"
    val timings = ConcurrentLinkedQueue<TrialTiming>()
    var completions = emptyList<Duration>()
        private set
    private val memory = TrialMemory()
    private val samples = mutableListOf<TrialReading>()
    private lateinit var idle: TrialReading
    private var remaining = -1
    private var setup = Duration.ZERO
    private var active = Duration.ZERO
    private var refill = Duration.ZERO
    private var total = Duration.ZERO

    suspend fun run() {
        check(memory.sample().children == 0)
        val start = TimeSource.Monotonic.markNow()
        suspend fun runArm(renderer: ScriptRenderer) {
            setup = start.elapsedNow()
            idle = memory.sample()
            check(idle.children == if (arm == Arm.READY) width else 0)
            val backend = DomBackend(renderer, { response(page.html(it.url.substringAfterLast('/'))) })
            measure(backend)
            val finished = TimeSource.Monotonic.markNow()
            if (renderer is WorkerTrial) renderer.awaitIdle()
            refill = finished.elapsedNow()
            check(memory.sample().children == idle.children)
        }
        if (arm == Arm.DEFAULT) {
            runArm(BundledRenderer(width))
        } else {
            withWorkerTrial(arm == Arm.READY, width, timings::add) { runArm(it) }
        }
        total = start.elapsedNow()
        remaining = memory.sample().children
        check(remaining == 0 && completions.size == jobs)
        check(timings.size == if (arm == Arm.DEFAULT) 0 else jobs)
    }

    private suspend fun measure(backend: DomBackend) = coroutineScope {
        val gate = CompletableDeferred<Unit>()
        val entered = TimeSource.Monotonic.markNow()
        val calls = (1..jobs).map { id ->
            async(start = CoroutineStart.UNDISPATCHED) {
                gate.await()
                val trace = backend.renderWithTrace(BrowserRequest("https://worker.test/$id"))
                check(trace.scriptErrors.isEmpty() && trace.responses.size == 1)
                check(trace.snapshot.htmlDocument { findSingle("#price").text } == id.toString())
                entered.elapsedNow()
            }
        }
        val sampler = launch {
            while (isActive) {
                samples.add(memory.sample())
                delay(SAMPLE_MS)
            }
        }
        try {
            gate.complete(Unit)
            completions = calls.awaitAll()
            active = entered.elapsedNow()
        } finally {
            sampler.cancelAndJoin()
        }
    }

    fun summary(): String = listOf(
        setup.inWholeNanoseconds, active.inWholeNanoseconds, refill.inWholeNanoseconds, total.inWholeNanoseconds,
        idle.children, idle.childRssKiB, idle.treeRssKiB, samples.maxOfOrNull { it.children },
        samples.mapNotNull { it.childRssKiB }.maxOrNull(), samples.mapNotNull { it.treeRssKiB }.maxOrNull(),
        samples.size, samples.count { it.incomplete }, remaining,
    ).joinToString(",") { it?.toString().orEmpty() }
}

private fun Page.html(value: String): String = when (this) {
    Page.STATIC -> """<output id="price">$value</output>"""
    Page.SCRIPT -> """
        <output id="price">pending</output>
        <script>document.getElementById('price').textContent = '$value'</script>
    """.trimIndent()
}
