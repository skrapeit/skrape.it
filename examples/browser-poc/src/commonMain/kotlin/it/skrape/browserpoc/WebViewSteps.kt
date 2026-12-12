package it.skrape.browserpoc

import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.BrowserStep
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.validate
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

internal fun BrowserRequest.requireDomActions() {
    if (steps.any { it is BrowserStep.Press }) {
        throw UnsupportedOperationException("This browser adapter does not support keyboard actions")
    }
}

internal suspend fun BrowserRequest.webViewTimeout(
    block: suspend (List<BrowserStep>) -> BrowserSnapshot,
): BrowserSnapshot {
    validate()
    requireDomActions()
    return withTimeoutOrNull(timeoutMillis.toLong()) { block(steps) }
        ?: throw BrowserTimeout("WebView request timed out")
}

internal suspend fun renderDom(steps: List<BrowserStep>, evaluate: suspend (String) -> String?): String {
    for (step in steps) {
        when (step) {
            is BrowserStep.JavaScript -> check(evaluate(scriptExpression(step.source)) == "ok") {
                "JavaScript action did not complete"
            }
            is BrowserStep.Press -> throw UnsupportedOperationException("This browser adapter does not support keyboard actions")
            is BrowserStep.Element -> performDomAction(step, evaluate)
        }
    }
    return checkNotNull(evaluate("document.documentElement.outerHTML"))
}

private suspend fun performDomAction(step: BrowserStep.Element, evaluate: suspend (String) -> String?) {
    val selector = jsString(step.selector)
    while (evaluate("document.querySelector($selector) ? 'ready' : 'waiting'") != "ready") {
        delay(40)
    }
    when (step) {
        is BrowserStep.WaitFor -> Unit
        is BrowserStep.Fill -> evaluate(
            """
            (() => {
                const input = document.querySelector($selector);
                input.value = ${jsString(step.value)};
                input.dispatchEvent(new Event('input', { bubbles: true }));
                input.dispatchEvent(new Event('change', { bubbles: true }));
            })()
            """.trimIndent(),
        )
        is BrowserStep.Click -> evaluate("document.querySelector($selector).click()")
    }
}
