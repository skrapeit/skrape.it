package it.skrape.browser

/**
 * A typed action on the first matching element, using the executor's selector and deadline rules.
 * Each control requires an explicit, versioned [capability] on a [BrowserControlExecutor].
 */
public sealed class BrowserControl(public val selector: String, public val capability: String) : BrowserOperation {
    init {
        require(selector.isNotBlank() && selector.length <= MAX_SELECTOR) { "Invalid control selector length" }
    }

    /** Choose the unique enabled option with this exact [value] in a single-select control. */
    public class Select(selector: String, public val value: String) : BrowserControl(selector, "control.select@1") {
        init {
            require(value.length <= MAX_VALUE) { "Invalid option value length" }
        }
    }

    /** Activate an enabled checkbox only if it is unchecked. */
    public class Check(selector: String) : BrowserControl(selector, "control.check@1")

    /** Activate an enabled checkbox only if it is checked. */
    public class Uncheck(selector: String) : BrowserControl(selector, "control.uncheck@1")

    /** Scroll the element into view. Lazy content may still need a wait. */
    public class ScrollTo(selector: String) : BrowserControl(selector, "control.scrollTo@1")

    /** Move the browser's mouse pointer over the element without pressing a button. */
    public class Hover(selector: String) : BrowserControl(selector, "control.hover@1")
}

/** A plan executor that declares each supported control independently of existing actions and conditions. */
public interface BrowserControlExecutor : BrowserPlanExecutor {
    public val supportedControls: Set<String>
}
