package it.skrape.browser.remote

import it.skrape.browser.BrowserAction
import it.skrape.browser.BrowserCondition
import it.skrape.browser.BrowserOperation
import it.skrape.browser.BrowserStep
import it.skrape.browser.Key
import it.skrape.browser.UnsupportedBrowserOperation
import it.skrape.browser.action
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

private const val CLICK = "action.click@1"
private const val FILL = "action.fill@1"
private const val WAIT = "action.wait@1"
private const val PRESS = "action.press@1"
private const val TEXT = "condition.text@1"
private const val ATTRIBUTE = "condition.attribute@1"
private const val COUNT = "condition.count@1"
private const val VISIBILITY = "condition.visibility@1"

internal val planActions = mapOf(
    BrowserAction.CLICK to CLICK,
    BrowserAction.FILL to FILL,
    BrowserAction.WAIT_FOR to WAIT,
    BrowserAction.PRESS to PRESS,
)
internal val planConditions = setOf(TEXT, ATTRIBUTE, COUNT, VISIBILITY)

internal fun BrowserOperation.identifier(index: Int): String = when (this) {
    is BrowserOperation.Action -> planActions[step.action]
    is BrowserCondition -> capability.takeIf { it in planConditions }
    else -> null
} ?: throw UnsupportedBrowserOperation(index, this)

internal fun BrowserOperation.encodeOperation(index: Int): JsonObject = buildJsonObject {
    put("type", identifier(index))
    when (val operation = this@encodeOperation) {
        is BrowserOperation.Action -> when (val step = operation.step) {
            is BrowserStep.Element -> {
                put("selector", step.selector)
                if (step is BrowserStep.Fill) put("value", step.value)
            }
            is BrowserStep.Press -> put("key", step.key.name)
            is BrowserStep.JavaScript -> throw UnsupportedBrowserOperation(index, operation)
        }
        is BrowserCondition -> {
            put("selector", operation.selector)
            when (operation) {
                is BrowserCondition.Text -> {
                    put("value", operation.value)
                    put("partial", operation.partial)
                }
                is BrowserCondition.Attribute -> {
                    put("name", operation.name)
                    put("value", operation.value)
                    put("partial", operation.partial)
                }
                is BrowserCondition.Count -> put("count", operation.count)
                is BrowserCondition.Visibility -> put("visible", operation.visible)
            }
        }
        else -> throw UnsupportedBrowserOperation(index, operation)
    }
}

internal class InvalidPlanOperation(val index: Int) : IllegalArgumentException()

internal fun decodeOperation(index: Int, encoded: JsonElement): BrowserOperation = try {
    encoded.jsonObject.operation(index)
} catch (_: IllegalArgumentException) {
    throw InvalidPlanOperation(index)
}

private fun JsonObject.flag(name: String): Boolean = literal(name).content.toBooleanStrict()

private fun JsonObject.operation(index: Int): BrowserOperation = when (string("type")) {
    CLICK -> {
        only("type", "selector")
        BrowserOperation.Action(BrowserStep.Click(string("selector")))
    }
    WAIT -> {
        only("type", "selector")
        BrowserOperation.Action(BrowserStep.WaitFor(string("selector")))
    }
    FILL -> {
        only("type", "selector", "value")
        BrowserOperation.Action(BrowserStep.Fill(string("selector"), string("value")))
    }
    PRESS -> {
        only("type", "key")
        if (string("key") != Key.Enter.name) throw UnsupportedBrowserOperation(index)
        BrowserOperation.Action(BrowserStep.Press(Key.Enter))
    }
    TEXT -> {
        only("type", "selector", "value", "partial")
        BrowserCondition.Text(string("selector"), string("value"), flag("partial"))
    }
    ATTRIBUTE -> {
        only("type", "selector", "name", "value", "partial")
        BrowserCondition.Attribute(string("selector"), string("name"), string("value"), flag("partial"))
    }
    COUNT -> {
        only("type", "selector", "count")
        BrowserCondition.Count(string("selector"), integer("count"))
    }
    VISIBILITY -> {
        only("type", "selector", "visible")
        BrowserCondition.Visibility(string("selector"), flag("visible"))
    }
    else -> throw UnsupportedBrowserOperation(index)
}
