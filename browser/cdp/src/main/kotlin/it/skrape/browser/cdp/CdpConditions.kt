package it.skrape.browser.cdp

import it.skrape.browser.BrowserCondition
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserTimeout
import java.util.concurrent.TimeoutException
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonPrimitive

internal fun CdpPage.awaitCondition(navigation: CdpNavigation, index: Int, condition: BrowserCondition) {
    val expression = condition.expression()
    val label = "step ${index + 1} (${condition.capability})"
    try {
        while (true) {
            val loader = mainFrame().text("loaderId")
            if (!navigation.loading && matches(expression, navigation, label)) {
                if (loader == mainFrame().text("loaderId") && !navigation.loading) return
            }
            Thread.sleep(minOf(SELECTOR_POLL_MILLIS, deadline.remainingMillis()))
        }
    } catch (_: BrowserTimeout) {
        throw BrowserTimeout("CDP timed out at $label")
    } catch (_: TimeoutException) {
        throw BrowserTimeout("CDP timed out at $label")
    }
}

private fun CdpPage.matches(expression: String, navigation: CdpNavigation, label: String): Boolean =
    try {
        evaluate(expression).jsonPrimitive.boolean
    } catch (_: BrowserFailure) {
        // A navigation can destroy the old execution context between the frame and DOM reads.
        if (!navigation.loading) throw BrowserFailure("CDP could not evaluate $label")
        false
    }

// Evaluate in the page and return a boolean. Neither field contents nor DOM handles cross the pipe.
internal fun BrowserCondition.expression(): String {
    val result = when (this) {
        is BrowserCondition.Count -> "return count === $count;"
        is BrowserCondition.Text -> compare("element?.textContent", value, partial)
        is BrowserCondition.Attribute -> compare("element?.getAttribute(${JsonPrimitive(name)})", value, partial)
        is BrowserCondition.Visibility -> """
            if (!element) return ${!visible};
            const style = getComputedStyle(element);
            const box = element.getBoundingClientRect();
            const shown = style.visibility === 'visible' && box.width > 0 && box.height > 0;
            return shown === $visible;
        """.trimIndent()
    }
    return """
        (() => {
            const roots = [document];
            let element, count = 0;
            for (const root of roots) {
                const matches = root.querySelectorAll(${JsonPrimitive(selector)});
                if (matches.length && ${this !is BrowserCondition.Count}) {
                    element = matches[0];
                    break;
                }
                count += matches.length;
                for (const node of root.querySelectorAll('*')) {
                    if (node.shadowRoot) roots.push(node.shadowRoot);
                }
            }
            $result
        })()
    """.trimIndent()
}

private fun compare(read: String, value: String, partial: Boolean): String {
    val test = if (partial) "actual.includes(${JsonPrimitive(value)})" else "actual === ${JsonPrimitive(value)}"
    return "const actual = $read; return typeof actual === 'string' && $test;"
}
