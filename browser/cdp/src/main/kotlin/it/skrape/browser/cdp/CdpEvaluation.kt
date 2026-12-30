package it.skrape.browser.cdp

import it.skrape.browser.BrowserEvaluation
import it.skrape.browser.BrowserEvaluationException
import it.skrape.browser.BrowserEvaluationException.Reason
import it.skrape.browser.BrowserExpression
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserPlan
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.BrowserTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonPrimitive

/** Per-render state, never retained on a shared backend. */
internal class CdpEvaluation(
    private val plan: BrowserPlan,
    private val source: BrowserExpression,
) : CdpExtension {
    private var step = plan.operations.size
    private var evaluating = false
    private var loader: String? = null
    private lateinit var json: String
    private lateinit var result: BrowserEvaluation
    override var capturedSnapshot: JsonObject? = null
        private set

    suspend fun read(backend: CdpBackend): BrowserEvaluation {
        try {
            backend.renderWith(plan, this)
        } catch (error: BrowserTimeout) {
            throw if (evaluating) BrowserTimeout("Browser evaluation timed out at step ${step + 1}") else error
        } catch (_: BrowserFailure) {
            // CDP command errors can contain arbitrary JavaScript exception text.
            throw BrowserFailure("Could not complete the browser evaluation")
        }
        return result
    }

    override fun afterActions(page: CdpPage, navigation: CdpNavigation) {
        evaluating = true
        // The last action can start a cross-document navigation before its loader commits.
        loader = page.mainFrame().text("loaderId")
        while (navigation.loading) {
            page.dispatchNextEvent()
            loader = page.mainFrame().text("loaderId")
        }
        if (loader == null) fail(Reason.NAVIGATION)
        source.waitUntil?.let { predicate ->
            val poll = predicateScript(predicate)
            while (!probe(page, navigation, poll)) {
                Thread.sleep(minOf(SELECTOR_POLL_MILLIS, page.deadline.remainingMillis()))
            }
            step++
        }
        val value = evaluate(page, navigation, resultScript(source.expression))
        json = (value["json"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: fail(Reason.NOT_JSON)
        if (json.length > BrowserEvaluation.MAX_BYTES ||
            json.encodeToByteArray().size > BrowserEvaluation.MAX_BYTES
        ) fail(Reason.BYTE_LIMIT)
        capturedSnapshot = value["snapshot"] as? JsonObject ?: fail(Reason.SCRIPT)
    }

    private fun probe(page: CdpPage, navigation: CdpNavigation, script: String): Boolean =
        evaluate(page, navigation, script)["ready"]?.jsonPrimitive?.booleanOrNull ?: fail(Reason.INVALID_PREDICATE)

    private fun evaluate(page: CdpPage, navigation: CdpNavigation, script: String): JsonObject {
        requireSamePage(page, navigation)
        val value = try {
            page.evaluate(script, awaitPromise = true) as? JsonObject
        } catch (_: BrowserFailure) {
            requireSamePage(page, navigation)
            fail(Reason.SCRIPT)
        }
        requireSamePage(page, navigation)
        if (value == null) fail(Reason.SCRIPT)
        value.text("error")?.let { code ->
            fail(Reason.entries.firstOrNull { it.name == code } ?: Reason.SCRIPT)
        }
        return value
    }

    override fun afterSnapshot(page: CdpPage, navigation: CdpNavigation, snapshot: BrowserSnapshot) {
        requireSamePage(page, navigation)
        // The page can replace JSON.stringify. Validate on the host before the final deadline check.
        result = try {
            BrowserEvaluation(snapshot, json, step)
        } catch (_: IllegalArgumentException) {
            fail(Reason.NOT_JSON)
        }
    }

    private fun requireSamePage(page: CdpPage, navigation: CdpNavigation) {
        if (loader != page.mainFrame().text("loaderId") || navigation.loading) fail(Reason.NAVIGATION)
    }

    private fun fail(reason: Reason): Nothing = throw BrowserEvaluationException(reason, step)
}
