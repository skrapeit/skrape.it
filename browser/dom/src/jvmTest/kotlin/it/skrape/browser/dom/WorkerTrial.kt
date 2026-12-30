package it.skrape.browser.dom

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

internal class TrialTiming(
    val queue: Duration,
    val waitForReady: Duration,
    val launch: Duration,
    val idle: Duration,
)

internal class WorkerTrial(
    renderer: ScriptRenderer,
    private val ready: suspend () -> Unit,
) : ScriptRenderer by renderer {
    /** Use only between bursts, when all borrowers have returned. Includes speculative refills. */
    suspend fun awaitIdle() = withTimeout(5.seconds) { ready() }
}

/**
 * Test-only comparison. Each slot owns at most one process, including startup and teardown.
 * The only difference between arms is when that process is requested. Both use the real
 * bundled renderer, isolation handshake, protocol checks and cancellation guard.
 */
internal suspend fun <T> withWorkerTrial(
    prestart: Boolean,
    parallelism: Int,
    observe: (TrialTiming) -> Unit = {},
    block: suspend (WorkerTrial) -> T,
): T = supervisorScope {
    val renderer = BundledRenderer(parallelism)
    val permits = Semaphore(parallelism)
    val slots = List(parallelism) { WorkerSlot(this, renderer, prestart) }
    val available = ConcurrentLinkedQueue(slots)
    try {
        val arm = ScriptRenderer { url, html, steps, services ->
            val start = TimeSource.Monotonic.markNow()
            permits.withPermit {
                val slot = available.remove()
                try {
                    slot.render(start.elapsedNow(), observe) { pipe ->
                        pipe.exchange(url, html, steps, services)
                    }
                } finally {
                    available.add(slot)
                }
            }
        }
        val trial = WorkerTrial(arm) { slots.forEach { it.awaitIdle() } }
        trial.awaitIdle()
        block(trial)
    } finally {
        // The supervisor waits for these children, including an unused or still starting refill.
        slots.forEach { it.close() }
    }
}

private class WorkerSlot(
    private val owner: CoroutineScope,
    private val renderer: BundledRenderer,
    private val prestart: Boolean,
) {
    private var next = refill()

    private fun refill() = if (prestart && owner.isActive) TrialWorker(owner, renderer) else null

    suspend fun awaitIdle() {
        next?.ready?.await()
    }

    suspend fun render(
        queued: Duration,
        observe: (TrialTiming) -> Unit,
        command: suspend (WorkerProtocol) -> RenderedDocument,
    ): RenderedDocument {
        owner.ensureActive()
        val claim = TimeSource.Monotonic.markNow()
        val worker = next ?: TrialWorker(owner, renderer)
        try {
            val prepared = worker.ready.await()
            // Count only time the process was ready before the borrower acquired its slot.
            val idle = (claim - prepared.since).coerceAtLeast(Duration.ZERO)
            val timing = TrialTiming(queued, claim.elapsedNow(), worker.timings.launch, idle)
            return worker.exchange(prepared.pipe, command).also { observe(timing) }
        } finally {
            // A timeout or failure must retire the child before releasing this slot. Never replay a command.
            withContext(NonCancellable) { worker.result.cancelAndJoin() }
            next = refill()
        }
    }

    fun close() {
        next?.result?.cancel()
    }
}

private class PreparedPipe(val pipe: WorkerProtocol) {
    val since = TimeSource.Monotonic.markNow()
}

private class TrialWorker(owner: CoroutineScope, renderer: BundledRenderer) {
    val ready = CompletableDeferred<PreparedPipe>()
    private val document = CompletableDeferred<RenderedDocument>()
    val timings = WorkerTimings()
    val result = owner.async {
        renderer.withWorker(session = false, timings = timings) { pipe ->
            ready.complete(PreparedPipe(pipe))
            document.await()
        }
    }.also { job ->
        job.invokeOnCompletion { error ->
            if (error != null) ready.completeExceptionally(error)
        }
    }

    // The borrower owns policy checks, resource calls and their coroutine context. If it is
    // cancelled during a blocking read, wake the original owner's process guard immediately.
    @Suppress("InjectDispatcher")
    suspend fun exchange(
        pipe: WorkerProtocol,
        command: suspend (WorkerProtocol) -> RenderedDocument,
    ): RenderedDocument = withContext(Dispatchers.IO) {
        val guard = launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                result.cancel()
            }
        }
        try {
            ensureActive()
            check(document.complete(command(pipe)))
            result.await()
        } finally {
            guard.cancel()
        }
    }
}
