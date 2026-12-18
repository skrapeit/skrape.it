package it.skrape.consumer

import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserStep
import it.skrape.browser.extract
import it.skrape.browser.dom.RenderedDocument
import it.skrape.browser.dom.DomBackend
import it.skrape.browser.skrape
import it.skrape.fetcher.SkrapeResponse
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PublishedDomTest {
    @Test
    fun rendersWithAnInjectedTransportAndRenderer() = runTest {
        val page = "https://example.test/"
        val backend = DomBackend(
            renderer = { url, html, steps, services ->
                assertEquals(BrowserStep.WaitFor("title"), steps.single())
                assertEquals("lang=de", services.cookies())
                RenderedDocument(html.replace("Hello", "Hallo"), url)
            },
            fetch = { request ->
                assertEquals(page, request.url)
                assertFalse(request.followRedirects)
                SkrapeResponse(
                    body = "<title>Hello</title>",
                    status = SkrapeResponse.Status(200, "OK"),
                    contentType = "text/html",
                    headers = mapOf("Set-Cookie" to listOf("lang=de")),
                    cookies = emptyList(),
                )
            },
        )
        val title = skrape(backend) {
            request {
                url = page
                actions { waitFor("title") }
            }
            extract { titleText }
        }
        assertEquals("Hallo", title)

        val trace = backend.renderWithTrace(BrowserRequest(page).apply { actions { waitFor("title") } })
        assertTrue(trace.responses.single().isDocument)
        assertEquals(200, trace.responses.single().status)
        assertTrue(trace.scriptErrors.isEmpty())
    }
}
