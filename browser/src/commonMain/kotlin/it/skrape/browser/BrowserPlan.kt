package it.skrape.browser

import it.skrape.SkrapeItDsl

/** One operation in a [BrowserPlan]. Executors reject unfamiliar operations before navigation. */
public interface BrowserOperation {
    /** Execute an existing browser step at this position. */
    public class Action(public val step: BrowserStep) : BrowserOperation
}

/** A read-only postcondition evaluated on the live page. No condition inserts markers into the DOM. */
public sealed class BrowserCondition(
    public val selector: String,
    public val capability: String,
) : BrowserOperation {
    init {
        require(selector.isNotBlank() && selector.length <= MAX_SELECTOR) { "Invalid condition selector length" }
    }

    /** Compare the first match's textContent literally, including whitespace. */
    public class Text(selector: String, public val value: String, public val partial: Boolean = false) :
        BrowserCondition(selector, "condition.text@1") {
        init {
            validateValue(value, partial)
        }
    }

    /** Require a present attribute on the first match. An empty value differs from a missing attribute. */
    public class Attribute(
        selector: String,
        public val name: String,
        public val value: String,
        public val partial: Boolean = false,
    ) : BrowserCondition(selector, "condition.attribute@1") {
        init {
            require(name.isNotBlank() && name.length <= MAX_NAME) { "Invalid condition attribute name" }
            validateValue(value, partial)
        }
    }

    /** Count every match in the document and its reachable open shadow roots. Zero includes absence. */
    public class Count(selector: String, public val count: Int) :
        BrowserCondition(selector, "condition.count@1") {
        init {
            require(count >= 0) { "Expected a non-negative element count" }
        }
    }

    /** A visible first match has a rendered box and visible CSS visibility. Hidden includes absence. */
    public class Visibility(selector: String, public val visible: Boolean) :
        BrowserCondition(selector, "condition.visibility@1")
}

internal const val MAX_SELECTOR = 1024
private const val MAX_NAME = 128
internal const val MAX_VALUE = 1024
private const val MAX_OPERATIONS = 64

private fun validateValue(value: String, partial: Boolean) {
    require(value.length <= MAX_VALUE && (!partial || value.isNotEmpty())) { "Invalid condition value length" }
}

/**
 * An ordered, immutable plan for one render. Supply options without steps, or use [plan] to
 * prepend a request's existing steps. The operation limit includes those steps.
 */
public class BrowserPlan(request: BrowserRequest, operations: List<BrowserOperation>) {
    private val options = request.snapshot()

    /** Return a fresh copy of the request options, without actions. */
    public val request: BrowserRequest get() = options.snapshot()

    public val operations: List<BrowserOperation> = buildList {
        require(operations.size <= MAX_OPERATIONS) { "Too many browser operations" }
        addAll(operations)
    }

    init {
        require(options.steps.isEmpty()) { "Specify actions in the plan" }
        options.validate()
    }

    /**
     * For capability checks only. Include the click of each observation when selecting the mode.
     * Execute the original [operations] so the observer and its click stay together.
     */
    public fun actionRequest(): BrowserRequest =
        request.apply { steps = operations.mapNotNull { it.stepForValidation() } }

    /** Check options and every operation before running any prefix of this plan. */
    public fun validateFor(backend: BrowserBackend) {
        val actions = actionRequest()
        val mode = backend.capabilities(actions.steps)
        try {
            mode.validate(actions)
        } catch (failure: UnsupportedBrowserAction) {
            val indexes = operations.indices.filter { operations[it].stepForValidation() != null }
            val index = indexes[failure.stepIndex]
            throw UnsupportedBrowserOperation(index, operations[index])
        }
        val supported = (backend as? BrowserPlanExecutor)?.supportedConditions.orEmpty()
        val controls = (backend as? BrowserControlExecutor)?.supportedControls.orEmpty()
        val observations = (backend as? BrowserObservationExecutor)?.supportedObservations.orEmpty()
        operations.forEachIndexed { index, operation ->
            val allowed = when (operation) {
                is BrowserOperation.Action -> backend !is BrowserPlanExecutor || mode.actions != null
                is BrowserCondition -> operation.capability in supported
                is BrowserControl -> operation.capability in controls
                is BrowserObservation ->
                    operation.capability in observations && BrowserAction.CLICK in mode.actions.orEmpty()
                else -> false
            }
            if (!allowed) throw UnsupportedBrowserOperation(index, operation)
        }
    }
}

private fun BrowserOperation.stepForValidation(): BrowserStep? = when (this) {
    is BrowserOperation.Action -> step
    is BrowserObservation -> BrowserStep.Click(click)
    else -> null
}

/**
 * A backend that opts into specific live-page conditions. Declare all supported legacy actions
 * in [capabilities]. An unknown action set cannot authorize actions in an extended plan.
 */
public interface BrowserPlanExecutor : BrowserBackend {
    /** Exact, versioned condition identifiers supported by this configuration. */
    public val supportedConditions: Set<String>

    /** Validate the entire plan, then execute it once within its request deadline. */
    public suspend fun execute(plan: BrowserPlan): BrowserSnapshot
}

/** Zero-based [stepIndex] in the original plan. The message omits all page and request data. */
public class UnsupportedBrowserOperation(public val stepIndex: Int, operation: BrowserOperation? = null) :
    UnsupportedOperationException("Unsupported browser operation at step ${stepIndex + 1} (${operation.label()})")

private fun BrowserOperation?.label(): String = when (this) {
    is BrowserOperation.Action -> step.action.name
    is BrowserCondition -> capability
    is BrowserControl -> capability
    is BrowserObservation -> capability
    else -> "unknown"
}

/** Execute a plan exactly once. Legacy backends can run plans containing only original steps. */
public suspend fun BrowserBackend.render(plan: BrowserPlan): BrowserSnapshot {
    plan.validateFor(this)
    return if (this is BrowserPlanExecutor) execute(plan) else render(plan.actionRequest())
}

/** Append operations to the existing steps without modifying this request. */
public fun BrowserRequest.plan(init: BrowserPlanBuilder.() -> Unit): BrowserPlan {
    val builder = BrowserPlanBuilder()
    steps.forEach(builder::action)
    builder.init()
    return BrowserPlan(copy(steps = emptyList()), builder.operations)
}

/** Interleave existing actions with conditions on the same live document. */
@SkrapeItDsl
@Suppress("TooManyFunctions") // Keep all typed operations on one DSL receiver.
public class BrowserPlanBuilder internal constructor() {
    internal val operations = mutableListOf<BrowserOperation>()

    internal fun action(step: BrowserStep) {
        operations.add(BrowserOperation.Action(step))
    }

    public fun fill(selector: String, value: String): Unit = action(BrowserStep.Fill(selector, value))
    public fun click(selector: String): Unit = action(BrowserStep.Click(selector))
    public fun press(key: Key): Unit = action(BrowserStep.Press(key))
    public fun javascript(source: String): Unit = action(BrowserStep.JavaScript(source))
    public fun waitFor(selector: String): Unit = action(BrowserStep.WaitFor(selector))

    /** Observe a top-level navigation to the exact [url]. The observer is armed before the single [click]. */
    public fun waitForNavigation(
        click: String,
        url: String,
        kind: BrowserNavigationKind = BrowserNavigationKind.DOCUMENT,
    ) {
        operations.add(BrowserObservation.Navigation(click, url, kind))
    }

    /** Observe a new response to a single [click]. Match [url], [method] and [status] exactly. */
    public fun waitForResponse(click: String, url: String, method: String = "GET", status: Int = 200) {
        operations.add(BrowserObservation.Response(click, url, method, status))
    }

    /** Choose by exact option value. A missing, disabled or duplicate value fails the render. */
    public fun select(selector: String, value: String) {
        operations.add(BrowserControl.Select(selector, value))
    }

    /** Set an enabled checkbox's checked state to true. A matching state emits no events. */
    public fun check(selector: String) {
        operations.add(BrowserControl.Check(selector))
    }

    /** Set an enabled checkbox's checked state to false. A matching state emits no events. */
    public fun uncheck(selector: String) {
        operations.add(BrowserControl.Uncheck(selector))
    }

    /** Scroll the target into view. Follow with a condition for asynchronous changes. */
    public fun scrollTo(selector: String) {
        operations.add(BrowserControl.ScrollTo(selector))
    }

    /** Move the browser pointer to the target's center without a click. */
    public fun hover(selector: String) {
        operations.add(BrowserControl.Hover(selector))
    }

    /** Match exact text, or a nonempty substring if [partial] is true. */
    public fun waitForText(selector: String, value: String, partial: Boolean = false) {
        operations.add(BrowserCondition.Text(selector, value, partial))
    }

    /** Match a present attribute exactly, or by nonempty substring if [partial] is true. */
    public fun waitForAttribute(selector: String, name: String, value: String, partial: Boolean = false) {
        operations.add(BrowserCondition.Attribute(selector, name, value, partial))
    }

    public fun waitForCount(selector: String, count: Int) {
        operations.add(BrowserCondition.Count(selector, count))
    }

    public fun waitForVisible(selector: String) {
        operations.add(BrowserCondition.Visibility(selector, visible = true))
    }

    public fun waitForHidden(selector: String) {
        operations.add(BrowserCondition.Visibility(selector, visible = false))
    }
}
