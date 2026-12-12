package it.skrape.browserpoc

import it.skrape.browser.BrowserStep
import it.skrape.browser.asFetcher
import it.skrape.browser.skrape
import it.skrape.fetcher.skrape
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

class RemoteBackendTest {
    @Test
    fun renderAndInteract() = runTest {
        val backend = RemoteBackend("http://127.0.0.1:38717/render")
        val response = skrape(backend.asFetcher()) {
            request {
                url = "http://127.0.0.1:38716/start"
                steps = listOf(BrowserStep.WaitFor("#ready"))
            }
            scrape()
        }
        assertEquals(418, response.responseStatus.code)
        assertEquals(setOf("first", "second"), response.cookies.map { it.name }.toSet())
        checkMobileFixture(backend)
        assertContains(response.responseBody, "async fetch completed")
    }
}
