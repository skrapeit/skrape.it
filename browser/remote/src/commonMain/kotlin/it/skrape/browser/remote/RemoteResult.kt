package it.skrape.browser.remote

import it.skrape.browser.BrowserEvaluation
import it.skrape.browser.BrowserEvaluationException.Reason
import it.skrape.browser.BrowserExpression
import it.skrape.browser.UnsupportedBrowserOption
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

internal fun operationLimit(evaluation: BrowserExpression?): Int = when {
    evaluation == null -> MAX_OPERATIONS
    evaluation.waitUntil == null -> MAX_OPERATIONS - 1
    else -> MAX_OPERATIONS - 2
}

internal fun JsonObject.resultIndex(offered: Set<String>, size: Int, readResult: Boolean): Int? {
    if (!readResult) {
        if ("resultSteps" in this) throw UnsupportedBrowserOption("Remote renderer", "a plain plan")
        return null
    }
    if (RESULT !in offered) throw UnsupportedBrowserOption("Remote renderer", "a configured result")
    val steps = integer("resultSteps")
    require(steps in 1..2 && integer("maxOperations") <= MAX_OPERATIONS - steps)
    return size + steps - 1
}

internal fun JsonObject.decodeResult(expectedIndex: Int): BrowserEvaluation {
    if ("navigation" in this) only("version", "url", "html", "navigation", "result")
    else only("version", "url", "html", "result")
    val value = required("result").jsonObject
    value.only("index", "json")
    require(value.integer("index") == expectedIndex)
    return BrowserEvaluation(decodeSnapshot(PLAN_VERSION), value.string("json"), expectedIndex)
}

internal fun Reason.validAt(index: Int, resultIndex: Int): Boolean = when (this) {
    Reason.SCRIPT, Reason.NAVIGATION -> true
    Reason.INVALID_PREDICATE -> index < resultIndex
    else -> index == resultIndex
}
