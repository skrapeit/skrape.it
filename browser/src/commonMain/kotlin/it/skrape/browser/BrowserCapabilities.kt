package it.skrape.browser

public enum class BrowserAction { WAIT_FOR, CLICK, FILL, PRESS, JAVASCRIPT }

/** Availability on a successful render. A supported header or cookie list can still be empty. */
public enum class BrowserSupport { GUARANTEED, CONDITIONAL, UNSUPPORTED, UNKNOWN }

public data class NavigationCapabilities(
    val status: BrowserSupport,
    val headers: BrowserSupport,
    val cookies: BrowserSupport,
    val responseUrl: BrowserSupport,
) {
    public constructor(all: BrowserSupport) : this(all, all, all, all)
}

/**
 * A null [actions] set means the engine is unknown. An empty set means render only.
 * [maxWaits] limits the number of CSS waits in one request.
 */
public data class BrowserCapabilities(
    val backend: String,
    val actions: Set<BrowserAction>? = null,
    val maxWaits: Int? = null,
    val navigation: NavigationCapabilities = NavigationCapabilities(BrowserSupport.UNKNOWN),
) {
    /** Reject the entire sequence before provisioning or navigating. Do not expose input values in errors. */
    public fun validate(steps: List<BrowserStep>) {
        var waits = 0
        steps.forEachIndexed { index, step ->
            if (actions != null && step.action !in actions) {
                throw UnsupportedBrowserAction(backend, index, step.action, "action is not supported")
            }
            if (step is BrowserStep.WaitFor && maxWaits != null && ++waits > maxWaits) {
                throw UnsupportedBrowserAction(backend, index, step.action, "at most $maxWaits CSS wait(s) allowed")
            }
        }
    }
}

public val BrowserStep.action: BrowserAction
    get() = when (this) {
        is BrowserStep.WaitFor -> BrowserAction.WAIT_FOR
        is BrowserStep.Click -> BrowserAction.CLICK
        is BrowserStep.Fill -> BrowserAction.FILL
        is BrowserStep.Press -> BrowserAction.PRESS
        is BrowserStep.JavaScript -> BrowserAction.JAVASCRIPT
    }

/** [stepIndex] is zero-based. The human-readable message numbers steps from one. */
public class UnsupportedBrowserAction(
    public val backend: String,
    public val stepIndex: Int,
    public val action: BrowserAction,
    reason: String,
) : UnsupportedOperationException("$backend rejected step ${stepIndex + 1} ($action): $reason")

public class NavigationUnavailable(message: String) : IllegalStateException(message)
