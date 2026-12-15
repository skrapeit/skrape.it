package it.skrape.browser.webview

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.BrowserStep
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.time.Duration.Companion.milliseconds

internal suspend fun renderDom(
    steps: List<BrowserStep>,
    evaluate: suspend (String) -> String?,
): BrowserSnapshot {
    steps.forEach { step ->
        when (step) {
            is BrowserStep.Element -> performElementAction(step, evaluate)
            is BrowserStep.JavaScript -> if (evaluate("(function () {\n${step.source}\n})(); 'ok'") != "ok") {
                throw BrowserFailure("JavaScript action failed in WebView")
            }
            is BrowserStep.Press -> error("Keyboard actions are rejected before creating the WebView")
        }
    }
    val snapshot = evaluate(SNAPSHOT_SCRIPT) ?: throw BrowserFailure("WebView could not read the resulting page")
    val page = Json.parseToJsonElement(snapshot).jsonObject
    return BrowserSnapshot(page.getValue("html").jsonPrimitive.content, page.getValue("url").jsonPrimitive.content)
}

private suspend fun performElementAction(step: BrowserStep.Element, evaluate: suspend (String) -> String?) {
    val selector = JsonPrimitive(step.selector)
    val action = when (step) {
        is BrowserStep.WaitFor -> ""
        is BrowserStep.Click -> "element.click();"
        is BrowserStep.Fill -> """
            element.value = ${JsonPrimitive(step.value)};
            element.dispatchEvent(new Event('input', { bubbles: true }));
            element.dispatchEvent(new Event('change', { bubbles: true }));
        """.trimIndent()
    }
    val script = """
        (() => {
            const element = document.querySelector($selector);
            if (!element) return 'waiting';
            $action
            return 'ok';
        })()
    """.trimIndent()
    var result = evaluate(script)
    while (result == "waiting") {
        delay(SELECTOR_POLL_INTERVAL)
        result = evaluate(script)
    }
    if (result != "ok") throw BrowserFailure("WebView could not execute the selector action")
}

private val SELECTOR_POLL_INTERVAL = 40.milliseconds
private const val SNAPSHOT_SCRIPT = """
    JSON.stringify({
        url: location.href,
        html: (document.doctype ? new XMLSerializer().serializeToString(document.doctype) : '') +
            document.documentElement.outerHTML
    })
""".trimIndent()
