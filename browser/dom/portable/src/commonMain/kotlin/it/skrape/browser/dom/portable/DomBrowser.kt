package it.skrape.browser.dom.portable

import it.skrape.quickjs.openQuickJs

/** Offline renderer for trusted fixtures only. Every document starts in a fresh QuickJS realm. */
public fun domBrowser(): DomBrowser = DomBrowser()

/** Runs synchronous inline scripts and the DOM timer queue. Never loads external resources. */
public class DomBrowser internal constructor() {
    /**
     * Execute trusted [html] off the UI thread, then run [actions] in document order.
     * Throws on script errors, navigation or exhausted budgets. No process sandbox is provided.
     */
    public fun renderHtml(html: String, actions: DomActions.() -> Unit = {}): String {
        require(html.length <= 1_000_000) { "Document exceeds the offline input budget" }
        val scripts = DomActions().apply(actions).scripts
        val call = buildString(html.length + 24) {
            append("renderOffline(")
            literal(html)
            append(",[")
            scripts.forEachIndexed { index, script ->
                if (index > 0) append(',')
                literal(script)
            }
            append("])")
        }
        require(call.length <= 1_048_576) { "Escaped document exceeds the QuickJS input budget" }
        return openQuickJs().use { js ->
            js.evaluate(runtime)
            js.evaluate(call)
        }
    }
}

/** Actions use the same DOM primitives and virtual timer queue as the isolated renderer. */
public class DomActions internal constructor() {
    internal val scripts: List<String>
        field = mutableListOf<String>()

    public fun click(selector: String): Unit = javascript("${target(selector)}el.focus();el.click()")

    public fun fill(selector: String, value: String): Unit =
        javascript("${target(selector)}fillControl(el,${value.quoted()})")

    public fun waitFor(selector: String): Unit = javascript("drainTasks(250);${target(selector)}")

    public fun pressEnter(): Unit = javascript("pressEnter()")

    public fun javascript(source: String) {
        require(scripts.size < 64 && source.length <= 16_384) { "Action budget exceeded" }
        scripts.add("(function(){\n$source\n}).call(window)")
    }

    private fun target(selector: String): String =
        "const el=actionTarget(${selector.quoted()});if(!el)throw Error('missing target');"

    private fun String.quoted(): String = buildString { literal(this@quoted) }
}

private fun StringBuilder.literal(value: String) {
    append('\'')
    for (char in value) when (char) {
        '\'', '\\' -> append('\\').append(char)
        '\n' -> append("\\n")
        '\r' -> append("\\r")
        '\u2028', '\u2029', '\u0000' -> append("\\u").append(char.code.toUShort().toHexString())
        else -> append(char)
    }
    append('\'')
}
