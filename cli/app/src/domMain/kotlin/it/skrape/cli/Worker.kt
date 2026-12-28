@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package it.skrape.cli

import it.skrape.browser.BrowserActions
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.dom.RenderedDocument
import kotlinx.serialization.json.*
import it.skrape.browser.dom.DomPageSession
import it.skrape.browser.dom.DomWorker
import it.skrape.cli.image.*
import kotlinx.cinterop.*
import kotlinx.coroutines.*
import kotlin.uuid.Uuid


internal actual val domPackaged = true

internal actual fun browser(): BrowserProvider {
    val digest = checkNotNull(worker_hash()?.toKString())
    val layout = if (worker_embedded() == 1) "embedded" else "companion"
    fun unavailable(reason: String) = BrowserProvider(reason, layout, digest)
    val image = ByteArray(worker_size())
    when (image.usePinned { worker_copy(it.addressOf(0)) }) {
        1 -> return unavailable("WORKER_MISSING")
        2 -> return unavailable("WORKER_MISMATCH")
    }
    val worker = try {
        DomWorker(image, digest)
    } catch (_: BrowserFailure) {
        return unavailable("WORKER_MISMATCH")
    }
    // Check isolation and the library protocol against inert data before accepting a page.
    val ready = worker.render("<p id='probe'>ready</p>", null, null)
    if (ready.html == null) return unavailable("ISOLATION_UNAVAILABLE")
    return BrowserProvider("READY", layout, digest, worker::render, worker.online(), worker::foreground)
}

private fun DomWorker.render(html: String, base: String?, plan: ActionPlan?): Snapshot = supervised {
    try {
        DomPageSession(this@render, html, base ?: "https://inline.invalid/").use { page ->
            perform(base, plan, page::snapshot)
        }
    } catch (_: BrowserTimeout) {
        Snapshot()
    } catch (_: BrowserFailure) {
        Snapshot()
    } catch (_: IllegalArgumentException) {
        Snapshot()
    }
}

internal fun <T> supervised(block: suspend () -> T): T = runBlocking {
    watch_stop()
    val pending = async(Dispatchers.IO) { block() }
    try {
        while (!pending.isCompleted && stop_signal() == 0) delay(5)
        if (stop_signal() != 0) {
            pending.cancelAndJoin()
            throw Interrupted(stop_signal())
        }
        pending.await()
    } finally {
        stop_watching()
    }
}

// Only host-generated tickets and validated ASCII IDs enter these fixed worker commands.
// Form values always travel through the typed fill operation.
internal class EnterGuard {
    private var ticket: Uuid? = null

    fun arm(selector: String): String {
        check(validTarget(selector, mutation = true))
        ticket = Uuid.random()
        return "armControl('$ticket','${selector.drop(1)}')"
    }

    fun consume(): String {
        val token = checkNotNull(ticket)
        ticket = null
        return "enterControl('$token')"
    }
}

internal suspend fun perform(
    base: String?,
    plan: ActionPlan?,
    snapshot: suspend (BrowserActions.() -> Unit) -> RenderedDocument,
    initial: RenderedDocument? = null,
    guard: EnterGuard = EnterGuard(),
    beforeStep: ((Snapshot) -> Unit)? = null,
): Snapshot {
    var current = initial ?: snapshot {}
    current.problem()?.let { return it }
    val observations = mutableListOf<JsonObject>()
    fun proof() = plan?.let {
        val receipt = buildJsonObject {
            put("planSha256", it.definition.digest())
            put("observations", JsonArray(observations))
        }
        ActionProof(it.definition, receipt.toString())
    }
    for ((index, step) in plan?.steps.orEmpty().withIndex()) {
        val number = index + 1
        val wait = step.operation == Operation.WAIT
        beforeStep?.invoke(Snapshot(
            base = current.url, error = if (wait) "WAIT_TIMEOUT" else "ACTION_UNCERTAIN",
            step = number, proof = proof(),
        ))
        if (!wait && step.operation != Operation.ENTER) {
            step.rejectTarget(current.html, number)?.let { return it.copy(proof = proof()) }
        }
        if (step.operation != Operation.ASSERT) {
            current = try {
                snapshot {
                    when (step.operation) {
                        Operation.CLICK -> click(step.selector)
                        Operation.FILL -> {
                            javascript(guard.arm(step.selector))
                            fill(step.selector, checkNotNull(plan).values.getValue(checkNotNull(step.parameter)))
                        }
                        Operation.ENTER -> javascript(guard.consume())
                        Operation.WAIT -> waitFor(step.selector)
                        Operation.ASSERT -> error("Assertions are read-only")
                    }
                }
            } catch (_: BrowserTimeout) {
                return Snapshot(error = if (wait) "WAIT_TIMEOUT" else "ACTION_UNCERTAIN", step = number, proof = proof())
            } catch (failure: BrowserFailure) {
                val absent = wait && failure.message.orEmpty().contains("missing target")
                return Snapshot(error = if (absent) "WAIT_TIMEOUT" else "ACTION_UNCERTAIN", step = number, proof = proof())
            }
        }
        current.problem(number)?.let { return it.copy(proof = proof()) }
        if (wait) step.rejectTarget(current.html, number)?.let { return it.copy(proof = proof()) }
        observations += checkpoint(index, step, current.html.digest())
    }
    val finalBase = current.url.takeUnless { base == null && it.startsWith("https://inline.invalid/") }
    return Snapshot(current.html, finalBase, proof = proof())
}

private fun RenderedDocument.problem(step: Int? = null): Snapshot? = when {
    html.encodeToByteArray().size > DOCUMENT_BYTES -> Snapshot(error = "LIMIT_REACHED", step = step)
    navigation != null || scriptErrors.isNotEmpty() || !url.isHttpUrl() || url.length > MAX_BASE_UNITS ->
        if (step == null) Snapshot() else Snapshot(error = "ACTION_UNCERTAIN", step = step)
    else -> null
}

private fun Action.rejectTarget(html: String, step: Int): Snapshot? {
    val count = targetCount(html, selector) ?: return Snapshot(error = "LIMIT_REACHED", step = step)
    return if (count == 1) null else Snapshot(error = "ACTION_TARGET_COUNT", step = step, matched = count)
}
