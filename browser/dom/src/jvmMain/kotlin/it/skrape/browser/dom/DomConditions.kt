package it.skrape.browser.dom

import it.skrape.browser.BrowserCondition
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserOperation
import it.skrape.browser.BrowserPlan
import it.skrape.browser.BrowserPlanExecutor
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.BrowserStep
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.UnsupportedBrowserOperation
import it.skrape.browser.protocol.PreviewWire
import it.skrape.browser.protocol.WorkerWire

/**
 * Opt into text, count and attribute conditions using the bundled JVM worker.
 * The worker advances virtual timers in 250 ms turns. Each extra observation consumes
 * one of the document's 64 action slots and shares the request's virtual wait budget.
 * A navigation resumes the pending condition on the destination in a new worker.
 * Visibility needs a browser with reliable layout and is rejected before navigation.
 */
public fun DomBackend.withConditions(): BrowserPlanExecutor = DomConditions(this)

private class DomConditions(private val backend: DomBackend) : BrowserPlanExecutor {
    private val renderer = requireNotNull(backend.renderer as? BundledRenderer) {
        "DOM conditions require the bundled renderer"
    }

    override val supportedConditions: Set<String> get() = setOf(
        "condition.text@1", "condition.count@1", "condition.attribute@1",
    )

    override fun capabilities(steps: List<BrowserStep>) = backend.capabilities(steps)
    override suspend fun render(request: BrowserRequest): BrowserSnapshot = backend.render(request)

    override suspend fun execute(plan: BrowserPlan): BrowserSnapshot {
        plan.validateFor(this)
        val steps = plan.operations.mapIndexed { index, operation ->
            val step = when (operation) {
                is BrowserOperation.Action -> operation.step
                is BrowserCondition -> BrowserStep.JavaScript(PreviewWire.read(operation.probe()))
                else -> throw UnsupportedBrowserOperation(index)
            }
            if (step.script(advanceTimers = true).encodeToByteArray().size > WorkerWire.SCRIPT_BYTES) {
                throw UnsupportedBrowserOperation(index, operation)
            }
            step
        }
        val run = ConditionRun(plan)
        val prepared = backend.withRenderer {
            ScriptRenderer { url, html, pending, services ->
                if (pending.isEmpty()) renderer.render(url, html, pending, services)
                else renderer.withWorker(session = true) { pipe ->
                    run.document(pipe, url, html, pending, services)
                }
            }
        }
        return prepared.render(plan.request.copy(steps = steps))
    }
}

private const val TURN_MS = 250

private class ConditionRun(private val plan: BrowserPlan) {
    private var remaining = plan.request.timeout.inWholeMilliseconds

    suspend fun document(
        pipe: WorkerProtocol,
        url: String,
        html: String,
        steps: List<BrowserStep>,
        services: DocumentServices,
    ): RenderedDocument {
        val offset = plan.operations.size - steps.size
        var retries = WorkerWire.ACTIONS - steps.size
        var cursor = 0
        while (true) {
            // Batch each prefix with its first probe. Only that probe may be repeated.
            val probe = (cursor until steps.size).firstOrNull { plan.operations[offset + it] is BrowserCondition }
            val end = probe?.plus(1) ?: steps.size
            val capture = probe?.let { Observation() }
            val result = pipe.exchange(url, html, steps.subList(cursor, end), services, capture)
            val move = result.navigation
            if (move != null) {
                // A timer can navigate during a probe. Recheck it against the destination.
                val completed = minOf(cursor + move.completedSteps, probe ?: end)
                return RenderedDocument(result.html, result.url, ScriptNavigation(move.destination, completed))
            }
            if (probe == null || (capture?.answer == "yes" && end == steps.size)) return result
            val index = offset + probe
            val label = "step ${index + 1} (${(plan.operations[index] as BrowserCondition).capability})"
            when (capture?.answer) {
                "yes" -> cursor = end
                "no" -> {
                    remaining -= TURN_MS
                    if (remaining <= 0 || retries-- <= 0) throw BrowserTimeout("DOM wait exhausted at $label")
                    cursor = probe
                }
                else -> throw BrowserFailure("DOM could not evaluate $label")
            }
        }
    }
}

// Use the existing bounded session preview result. Do not write to the document or inject a selector marker.
private class Observation : WorkerCapture {
    override val inert = false
    override val preview = true
    var answer: String? = null
        private set

    override fun accept(document: RenderedDocument, raw: String) = Unit
    override fun details(styles: String, data: String) {
        answer = data
    }
}

private fun BrowserCondition.probe(): String {
    val css = selector.jsLiteral()
    val body = when (this) {
        is BrowserCondition.Count -> """
            const roots = [document];
            let count = 0;
            for (const root of roots) {
                count += root.querySelectorAll($css).length;
                for (const node of root.querySelectorAll('*')) {
                    if (node.shadowRoot) roots.push(node.shadowRoot);
                }
            }
            return count === $count;
        """.trimIndent()
        is BrowserCondition.Text -> compare("actionTarget($css)?.textContent", value, partial)
        is BrowserCondition.Attribute ->
            compare("actionTarget($css)?.getAttribute(${name.jsLiteral()})", value, partial)
        is BrowserCondition.Visibility -> error("Visibility is unavailable in the DOM worker")
    }
    return "(() => { try { return (() => { $body })() ? 'yes' : 'no' } catch (_) { return 'invalid' } })()"
}

private fun compare(read: String, value: String, partial: Boolean): String {
    val test = if (partial) "actual.includes(${value.jsLiteral()})" else "actual === ${value.jsLiteral()}"
    return "const actual = $read; return typeof actual === 'string' && $test;"
}
