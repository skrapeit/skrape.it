package it.skrape.browser

import it.skrape.SkrapeException

private const val MAX_SOURCE_BYTES = 16 * 1024
private const val MAX_STEPS = 64

/**
 * A trusted JavaScript [expression] to read once after the plan. A non-null [waitUntil]
 * is a boolean predicate that may run many times and must be safe to repeat. Both may
 * return promises. Each source must be nonblank and fit in 16 KiB of UTF-8.
 * Never construct either source from page data or accept it from a declarative job.
 */
public class BrowserExpression(
    @Language("JavaScript") public val expression: String,
    @Language("JavaScript") public val waitUntil: String? = null,
) {
    init {
        requireSource(expression)
        waitUntil?.let(::requireSource)
    }

    /** Zero-based index of the final read, including a preceding predicate when present. */
    public fun resultIndex(plan: BrowserPlan): Int =
        plan.operations.size + if (waitUntil == null) 0 else 1

    /** Validate all options, steps and required result capabilities before loading the page. */
    public fun validateFor(plan: BrowserPlan, backend: BrowserBackend) {
        require(resultIndex(plan) < MAX_STEPS) { "Too many browser operations" }
        requireSupport(backend)
        plan.validateFor(backend)
    }

    /** Require explicit support for both the read and any preceding predicate. */
    public fun requireSupport(backend: BrowserBackend) {
        val supported = (backend as? BrowserEvaluator)?.supportedEvaluations.orEmpty()
        if ("result.json@1" !in supported) throw UnsupportedBrowserOption("Browser", "JSON evaluation")
        if (waitUntil != null && "condition.predicate@1" !in supported) {
            throw UnsupportedBrowserOption("Browser", "a JavaScript predicate")
        }
    }
}

private fun requireSource(value: String) {
    val withinLimit = value.length <= MAX_SOURCE_BYTES && value.encodeToByteArray().size <= MAX_SOURCE_BYTES
    require(withinLimit && value.isNotBlank()) { "Invalid JavaScript expression length" }
}

/**
 * The [snapshot] and the JSON text from a single evaluation. [stepIndex] counts from zero.
 * The JSON literal `null` is a successful value. Reading [json] again never replays the plan.
 * The constructor rejects malformed JSON, duplicate keys and values above the documented limits.
 * Treat the result and snapshot as sensitive. The default description omits both.
 */
public class BrowserEvaluation(
    public val snapshot: BrowserSnapshot,
    public val json: String,
    public val stepIndex: Int,
) {
    public companion object {
        /** Maximum UTF-8 byte count of the serialized JSON value. */
        public const val MAX_BYTES: Int = 64 * 1024

        /** Maximum nesting of JSON arrays and objects, including the outermost container. */
        public const val MAX_DEPTH: Int = 16
    }

    init {
        require(stepIndex in 0 until MAX_STEPS) { "Invalid browser result index" }
        require(json.isNotBlank() && json.length <= MAX_BYTES && json.encodeToByteArray().size <= MAX_BYTES) {
            "Invalid browser result size"
        }
        require(validResult(json)) { "Invalid browser result" }
    }
}

/** A trusted executor that explicitly opts in to each supported evaluation operation. */
public interface BrowserEvaluator : BrowserPlanExecutor {
    /** Exact capability identifiers, `result.json@1` and optionally `condition.predicate@1`. */
    public val supportedEvaluations: Set<String>

    /** Check [BrowserExpression.validateFor] before execution and share one deadline with the plan. */
    public suspend fun evaluate(plan: BrowserPlan, source: BrowserExpression): BrowserEvaluation
}

/**
 * Run one plan, optionally wait for a trusted boolean [waitUntil], then read [expression] once.
 * An unsupported backend fails before the first action. [BrowserEvaluationException] reports
 * page or value failures. A deadline still raises [BrowserTimeout] and cancellation propagates.
 */
public suspend fun BrowserBackend.evaluate(
    plan: BrowserPlan,
    @Language("JavaScript") expression: String,
    @Language("JavaScript") waitUntil: String? = null,
): BrowserEvaluation {
    val source = BrowserExpression(expression, waitUntil)
    source.validateFor(plan, this)
    return (this as BrowserEvaluator).evaluate(plan, source)
}

/** A bounded failure description without JavaScript, page values, URLs or browser exception text. */
public class BrowserEvaluationException(public val reason: Reason, public val stepIndex: Int) :
    SkrapeException("Browser evaluation failed at step ${stepIndex + 1} ($reason)") {
    /** A failed execution or serialization, distinct from a timeout and from a successful JSON null. */
    public enum class Reason {
        SCRIPT, UNDEFINED, NOT_JSON, CYCLE, DEPTH_LIMIT, BYTE_LIMIT, INVALID_PREDICATE, NAVIGATION,
    }
}
