package it.skrape.consumer

import it.skrape.browser.BrowserAction
import it.skrape.browser.BrowserCapabilities
import it.skrape.browser.BrowserCondition
import it.skrape.browser.BrowserOperation
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.BrowserStep
import it.skrape.browser.BrowserSupport
import it.skrape.browser.Key
import it.skrape.browser.Navigation
import it.skrape.browser.action
import it.skrape.browser.plan
import kotlin.test.Test
import kotlin.test.assertEquals

/** These named calls and exhaustive expressions catch source changes that ABI validation can miss. */
class PublishedBrowserContractTest {
    @Test
    fun interleavesActionsAndVersionedConditions() {
        val request = BrowserRequest(url = "https://example.test/")
        val plan = request.plan {
            click("#large")
            waitForText("#price", "499", partial = true)
            waitForAttribute("#price", name = "data-sku", value = "large")
            waitForCount(".pending", count = 0)
            waitForVisible("#price")
            waitForHidden(".spinner")
        }
        assertEquals(BrowserAction.CLICK, (plan.operations.first() as BrowserOperation.Action).step.action)
        assertEquals(
            listOf(
                "condition.text@1", "condition.attribute@1", "condition.count@1",
                "condition.visibility@1", "condition.visibility@1",
            ),
            plan.operations.filterIsInstance<BrowserCondition>().map { it.capability },
        )
        assertEquals(emptyList(), request.steps)
    }

    @Test
    fun legacyPlansCanStillBeClassifiedAndCopied() {
        val steps = listOf(
            BrowserStep.WaitFor(selector = "form"),
            BrowserStep.Fill(selector = "input", value = "example"),
            BrowserStep.Click(selector = "button"),
            BrowserStep.Press(key = Key.Enter),
            BrowserStep.JavaScript(source = "document.title"),
        )
        val request = BrowserRequest(url = "https://example.test/").copy(steps = steps)
        val mode = BrowserCapabilities(backend = "Fixture", actions = BrowserAction.entries.toSet())
        mode.validate(request)
        assertEquals(listOf("form", "input", "button", "Enter", "script"), request.steps.map(::target))
        val elementSteps = request.steps.filter { step ->
            when (step.action) {
                BrowserAction.WAIT_FOR, BrowserAction.FILL, BrowserAction.CLICK -> true
                BrowserAction.PRESS, BrowserAction.JAVASCRIPT -> false
            }
        }
        assertEquals(request.steps.filterIsInstance<BrowserStep.Element>(), elementSteps)
        val snapshot = BrowserSnapshot(html = "done", url = request.url)
        val response = snapshot.copy(navigation = Navigation(status = 200, responseUrl = request.url))
        assertEquals(200, response.navigation?.status)
        val support = when (mode.navigation.status) {
            BrowserSupport.UNKNOWN -> "unknown"
            BrowserSupport.GUARANTEED -> "available"
            BrowserSupport.CONDITIONAL -> "conditional"
            BrowserSupport.UNSUPPORTED -> "unavailable"
        }
        assertEquals("unknown", support)
    }

    private fun target(step: BrowserStep): String = when (step) {
        is BrowserStep.Element -> when (step) {
            is BrowserStep.WaitFor, is BrowserStep.Fill, is BrowserStep.Click -> step.selector
        }
        is BrowserStep.Press -> when (step.key) {
            Key.Enter -> "Enter"
        }
        is BrowserStep.JavaScript -> "script"
    }
}
