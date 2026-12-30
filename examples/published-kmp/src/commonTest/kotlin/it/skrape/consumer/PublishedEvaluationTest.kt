package it.skrape.consumer

import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserEvaluation
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.UnsupportedBrowserOption
import it.skrape.browser.evaluate
import it.skrape.browser.plan
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class PublishedEvaluationTest {
    @Test
    fun decodesTheSameStoredResultAsTypedKotlinData() {
        val result = BrowserEvaluation(
            snapshot = BrowserSnapshot("<h1>Large</h1>", "https://shop.test/"),
            json = """{"sku":"large","price":"499"}""",
            stepIndex = 0,
        )
        repeat(2) {
            val variant = Json.decodeFromString<Map<String, String>>(result.json)
            assertEquals("large", variant["sku"])
            assertEquals("499", variant["price"])
        }
    }

    @Test
    fun refusesUnqualifiedBackendsBeforeClicking() = runTest {
        val plan = BrowserRequest("https://shop.test/").plan { click("#large") }
        val browser = BrowserBackend { error("Unexpected navigation") }
        assertFailsWith<UnsupportedBrowserOption> {
            browser.evaluate(plan, expression = "window.variant", waitUntil = "window.ready === true")
        }
    }
}
