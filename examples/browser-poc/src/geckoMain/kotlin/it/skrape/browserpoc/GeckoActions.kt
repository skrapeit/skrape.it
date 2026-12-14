package it.skrape.browserpoc

import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserStep
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal fun BrowserRequest.encodeGeckoRequest(): JsonObject = buildJsonObject {
    put("url", url)
    put("timeout", timeout.inWholeMilliseconds)
    put("steps", buildJsonArray {
        steps.forEach { step ->
            add(buildJsonObject {
                if (step is BrowserStep.Element) put("selector", step.selector)
                when (step) {
                    is BrowserStep.JavaScript -> {
                        put("type", "javascript")
                        put("expression", scriptExpression(step.source))
                    }
                    is BrowserStep.WaitFor -> put("type", "wait")
                    is BrowserStep.Click -> put("type", "click")
                    is BrowserStep.Press -> throw UnsupportedOperationException("GeckoView does not support keyboard actions")
                    is BrowserStep.Fill -> {
                        put("type", "fill")
                        put("value", step.value)
                    }
                }
            })
        }
    })
}
