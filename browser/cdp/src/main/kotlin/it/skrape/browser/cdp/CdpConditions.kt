package it.skrape.browser.cdp

import it.skrape.browser.BrowserCondition
import kotlinx.serialization.json.JsonPrimitive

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
