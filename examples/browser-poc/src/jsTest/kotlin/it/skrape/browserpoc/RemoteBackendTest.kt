package it.skrape.browserpoc

import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserStep
import it.skrape.browser.asFetcher
import it.skrape.fetcher.skrape
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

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
        checkFormFixture(backend, includeJavaScript = false)
        assertContains(response.responseBody, "async fetch completed")
    }

    @Test
    fun rejectsJavaScriptForTheFixtureEndpoint() = runTest {
        val backend = RemoteBackend("http://127.0.0.1:38717/render")
        val request = BrowserRequest(url = "http://127.0.0.1:38716/static").apply {
            actions { javascript("document.title = 'changed'") }
        }
        assertFailsWith<UnsupportedOperationException> { backend.render(request) }
    }
}
