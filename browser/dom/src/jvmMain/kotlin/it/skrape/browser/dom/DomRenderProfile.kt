package it.skrape.browser.dom

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSnapshot
import kotlin.time.Duration
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.TimeSource

/**
 * Measurements and the [snapshot] from one render. Durations are elapsed time, including
 * scheduling delays. [parentWait] can overlap [transport]. Do not sum the fields to get [elapsed].
 * The measurements retain no response bodies, page errors or request details beyond the snapshot.
 */
public class DomRenderProfile internal constructor(
    public val snapshot: BrowserSnapshot,
    public val elapsed: Duration,
    network: TransportMetrics,
    workers: WorkerTimings,
) {
    /** Calls to the configured transport, including redirects and preflights. */
    public val requests: Int = network.requests
    /** Total UTF-8 bytes of request bodies, excluding headers. */
    public val requestBodyBytes: Long = network.requestBytes
    /** Response bytes charged to the session, using UTF-8 for decoded text. */
    public val responseBodyBytes: Long = network.responseBytes
    /** Size of the final HTML in UTF-8. */
    public val snapshotBytes: Int = snapshot.html.encodeToByteArray().size
    /** Time spent in the transport across all hops. */
    public val transport: Duration = network.elapsed
    /** Number of single-use workers. A non-HTML response can use none. */
    public val documents: Int = workers.documents
    /** Time from starting each worker through its isolation handshake, including first extraction. */
    public val launch: Duration = workers.launch
    /** Engine and page initialization, including creation of the JavaScript realm when needed. */
    public val initialization: Duration = workers.initialization
    /** HTML parsing excluding time spent initializing, running scripts or waiting for the host. */
    public val parsing: Duration = workers.parsing
    /** Script and action execution, excluding time waiting for the host. */
    public val scripting: Duration = workers.scripting
    /** Building snapshot fields in the worker, excluding the final pipe write. */
    public val serialization: Duration = workers.serialization
    /** Worker time spent exchanging resources, policy decisions and cookies with the parent. */
    public val parentWait: Duration = workers.parentWait
    /** Number of reported script errors across all rendered documents. */
    public val scriptErrors: Int = workers.errors
}

/**
 * Profile one live render on the bundled JVM renderer with the existing deadline, permissions,
 * resource selection and worker limits. A call may perform writes. Reading the result never
 * repeats them. Each call owns its counters. Ordinary rendering sends no timing frames.
 *
 * @throws IllegalArgumentException if this backend uses a different renderer, before any transport call.
 * @throws BrowserFailure if the isolated worker returns an invalid measurement.
 */
public suspend fun DomBackend.renderWithProfile(request: BrowserRequest): DomRenderProfile {
    val bundled = requireNotNull(renderer as? BundledRenderer) { "Profiling requires the bundled renderer" }
    val workers = WorkerTimings()
    val network = TransportMetrics()
    val measured = withRenderer {
        ScriptRenderer { url, html, steps, services ->
            val result = bundled.withWorker(session = false, timings = workers) { pipe ->
                pipe.exchange(url, html, steps, services)
            }
            workers.errors += result.scriptErrors.size
            result
        }
    }
    val start = TimeSource.Monotonic.markNow()
    val page = measured.renderMeasured(request, network)
    return DomRenderProfile(page, start.elapsedNow(), network, workers)
}

internal class WorkerTimings {
    var launch = Duration.ZERO
    var errors = 0
    var documents = 0
        private set
    var initialization = Duration.ZERO
        private set
    var parsing = Duration.ZERO
        private set
    var scripting = Duration.ZERO
        private set
    var serialization = Duration.ZERO
        private set
    var parentWait = Duration.ZERO
        private set

    fun record(frame: String) {
        val fields = frame.split(' ')
        requireBrowser(fields.size == FRAME_FIELDS && fields.first() == "v1", INVALID)
        val [init, parse, script, serialize, wait] = fields.drop(1).map { token ->
            val value = token.toLongOrNull()
            if (value == null || value !in 0..MAX_NANOS || value.toString() != token) throw BrowserFailure(INVALID)
            value.nanoseconds
        }
        initialization += init
        parsing += parse
        scripting += script
        serialization += serialize
        parentWait += wait
        documents++
    }
}

private const val INVALID = "Invalid DOM worker profile"
private const val FRAME_FIELDS = 6
private const val MAX_NANOS = 1_000_000L * Int.MAX_VALUE
