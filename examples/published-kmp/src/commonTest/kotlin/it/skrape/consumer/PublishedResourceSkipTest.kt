package it.skrape.consumer

import it.skrape.browser.BrowserRequest
import it.skrape.browser.dom.DomBackend
import it.skrape.browser.dom.RenderedDocument
import it.skrape.browser.dom.ResourcePolicy
import it.skrape.fetcher.SkrapeResponse
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PublishedResourceSkipTest {
    @Test
    fun skippingAnEmbeddingKeepsDocumentAndDataReadsReplayable() = runTest {
        val page = "https://shop.test/offer"
        val data = "https://shop.test/price"
        val request = BrowserRequest(page)
        val calls = mutableListOf<String>()
        val browser = DomBackend(
            renderer = { url, _, _, services ->
                RenderedDocument(checkNotNull(services.resource(data)), url)
            },
            fetch = {
                calls += it.url
                val body = if (it.url == page) "loading" else "€42"
                SkrapeResponse(body, SkrapeResponse.Status(200, "OK"), "text/html", emptyMap(), cookies = emptyList())
            },
        ).withSkippedResources(urls = setOf(page, data)).withResourcePolicy(ResourcePolicy.BROWSER)

        val fixture = browser.record(request, source = "price") { true }
        assertTrue(fixture.complete)
        assertEquals("€42", browser.replay(request, fixture).html)
        assertEquals(listOf(page, data), calls)
        assertEquals("€42", browser.withSkippedResources(emptySet()).render(request).html)
        assertEquals(listOf(page, data, page, data), calls)
    }
}
