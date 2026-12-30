package it.skrape.browser

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs

class BrowserObservationsTest {
    private val request = BrowserRequest("https://example.test/shop")
    private val target = "https://example.test/item?a=1&b=2&a=3"

    @Test
    fun projectsEachClickForCapabilityChecksAndExecutesOnlyTheOriginalPlan() = runTest {
        val plan = request.plan {
            click("#open")
            waitForNavigation(click = "#item", url = target)
            waitForResponse(click = "#price", url = target)
            waitForText("#total", "499")
        }
        val navigation = assertIs<BrowserObservation.Navigation>(plan.operations[1])
        assertEquals("#item", navigation.click)
        assertEquals(target, navigation.url)
        assertEquals(BrowserNavigationKind.DOCUMENT, navigation.kind)
        val response = assertIs<BrowserObservation.Response>(plan.operations[2])
        assertEquals("#price", response.click)
        assertEquals(target, response.url)
        assertEquals("GET", response.method)
        assertEquals(200, response.status)
        val clicks = listOf("#open", "#item", "#price").map { BrowserStep.Click(it) }
        assertEquals(clicks, plan.actionRequest().steps)
        val engine = ObservationExecutor()
        engine.render(plan)
        assertEquals(listOf(plan), engine.executed)
    }

    @Test
    fun matchesSameDocumentChangesAndCaseSensitiveExtensionMethods() {
        val plan = request.plan {
            waitForNavigation("#details", "$target#details", BrowserNavigationKind.FRAGMENT)
            waitForNavigation("#back", request.url, BrowserNavigationKind.HISTORY)
            waitForResponse("#send", "http://[::1]:8080/api?user=a@b", method = "Update-2", status = 599)
        }
        val fragment = assertIs<BrowserObservation.Navigation>(plan.operations[0])
        assertEquals("$target#details", fragment.url)
        assertEquals(BrowserNavigationKind.FRAGMENT, fragment.kind)
        assertEquals(BrowserNavigationKind.HISTORY, assertIs<BrowserObservation.Navigation>(plan.operations[1]).kind)
        val response = assertIs<BrowserObservation.Response>(plan.operations[2])
        assertEquals("Update-2", response.method)
        assertEquals(599, response.status)
    }

    @Test
    fun requiresAnExplicitClickCapabilityEvenWhenTheObservationIsDeclared() = runTest {
        val plan = request.plan { waitForText("#state", "ready"); waitForNavigation("#go", target) }
        for (actions in listOf(null, emptySet(), setOf(BrowserAction.WAIT_FOR))) {
            val engine = ObservationExecutor(actions)
            val failure = assertFailsWith<UnsupportedBrowserOperation> { engine.render(plan) }
            assertEquals(1, failure.stepIndex)
            assertEquals("Unsupported browser operation at step 2 (observe.navigation@1)", failure.message)
            assertEquals(emptyList(), engine.executed)
        }
    }

    @Test
    fun checksObservedClicksAgainstTheModeForTheEntireSequence() = runTest {
        val engine = ObservationExecutor(maxClicks = 2)
        val plan = request.plan {
            waitForText("#state", "ready")
            waitForNavigation("#item", target)
            click("#options")
            waitForResponse("#price", target)
        }
        val failure = assertFailsWith<UnsupportedBrowserOperation> { engine.render(plan) }
        assertEquals(1, failure.stepIndex)
        assertEquals("Unsupported browser operation at step 2 (observe.navigation@1)", failure.message)
        assertEquals(emptyList(), engine.executed)
    }

    @Test
    fun preservesTheOriginalIndexOfAnUnsupportedActionAfterAnObserver() = runTest {
        val engine = ObservationExecutor()
        val plan = request.plan {
            waitForNavigation("#item", target)
            waitForText("#state", "ready")
            fill("#private", "secret")
        }
        val failure = assertFailsWith<UnsupportedBrowserOperation> { engine.render(plan) }
        assertEquals(2, failure.stepIndex)
        assertEquals("Unsupported browser operation at step 3 (FILL)", failure.message)
        assertEquals(emptyList(), engine.executed)
    }

    @Test
    fun rejectsAnUnknownObserverRevisionBeforeAnyActionWithoutDisclosingInputs() = runTest {
        val engine = ObservationExecutor(supportedObservations = setOf("observe.navigation@1", "observe.response@2"))
        val plan = request.plan {
            click("#open")
            waitForNavigation("#item", target)
            waitForResponse("#private", "$target&token=secret", "private-method", 201)
        }
        val failure = assertFailsWith<UnsupportedBrowserOperation> { engine.render(plan) }
        assertEquals(2, failure.stepIndex)
        assertEquals("Unsupported browser operation at step 3 (observe.response@1)", failure.message)
        assertEquals(emptyList(), engine.executed)
        val legacy = BrowserBackend { error("Unexpected navigation") }
        assertFailsWith<UnsupportedBrowserOperation> { legacy.render(plan) }
    }

    @Test
    fun refusesMalformedTargetsAndCredentialsWithoutIncludingThemInErrors() {
        val invalid = listOf(
            "/private", "ftp://private/", "https:///private", "https://:80/private",
            "https://private@example.test/", "https://name:private@example.test/", "https://example.test:65536/private",
            "https://example.test/private path", "https://example.test/private\n",
            "https://[abc]/private", "https://[1::2::3]/private", "https://[12345::1]/private",
            "https://[::1/private", "https://example.test]/private",
        )
        for (url in invalid) {
            val failure = assertFailsWith<IllegalArgumentException> { request.plan { waitForNavigation("#go", url) } }
            assertFalse("private" in failure.message.orEmpty())
        }
    }

    @Test
    fun rejectsInvalidClickSelectorsFragmentsMethodsAndStatusCodesBeforeExecution() {
        assertFailsWith<IllegalArgumentException> { request.plan { waitForNavigation(" ", target) } }
        assertFailsWith<IllegalArgumentException> { request.plan { waitForResponse("a".repeat(1025), target) } }
        assertFailsWith<IllegalArgumentException> { request.plan { waitForResponse("#go", "$target#") } }
        for (method in listOf("", "BAD METHOD", "GÉT", "GET\r\n", "GET/")) {
            assertFailsWith<IllegalArgumentException> { request.plan { waitForResponse("#go", target, method) } }
        }
        for (status in listOf(199, 600)) {
            assertFailsWith<IllegalArgumentException> {
                request.plan { waitForResponse("#go", target, status = status) }
            }
        }
    }

    private class ObservationExecutor(
        private val actions: Set<BrowserAction>? = setOf(BrowserAction.CLICK),
        override val supportedObservations: Set<String> = setOf("observe.navigation@1", "observe.response@1"),
        private val maxClicks: Int = Int.MAX_VALUE,
    ) : BrowserObservationExecutor {
        val executed = mutableListOf<BrowserPlan>()
        override val supportedConditions = setOf("condition.text@1")
        override fun capabilities(steps: List<BrowserStep>): BrowserCapabilities {
            val tooManyClicks = steps.count { it is BrowserStep.Click } > maxClicks
            return BrowserCapabilities("test", if (tooManyClicks) actions?.minus(BrowserAction.CLICK) else actions)
        }
        override suspend fun render(request: BrowserRequest): BrowserSnapshot = error("Unexpected legacy render")

        override suspend fun execute(plan: BrowserPlan): BrowserSnapshot {
            executed += plan
            return BrowserSnapshot("ready", plan.request.url)
        }
    }
}
