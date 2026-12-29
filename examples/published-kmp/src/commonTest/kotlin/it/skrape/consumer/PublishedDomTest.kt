package it.skrape.consumer

import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserStep
import it.skrape.browser.dom.DomBackend
import it.skrape.browser.dom.DomOmission
import it.skrape.browser.dom.DomRecording
import it.skrape.browser.dom.RenderedDocument
import it.skrape.browser.dom.ScriptNavigation
import it.skrape.browser.extract
import it.skrape.browser.skrape
import it.skrape.core.pageMetadata
import it.skrape.fetcher.Request
import it.skrape.fetcher.SkrapeResponse
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PublishedDomTest {
    @Test
    fun recordsOnlyTheApprovedPublicFixture() = runTest {
        val page = "https://example.test/fixture"
        val backend = DomBackend(
            renderer = { url, html, _, _ -> RenderedDocument(html, url) },
            fetch = {
                SkrapeResponse("abc", SkrapeResponse.Status(200, "OK"), "text/html", emptyMap(), cookies = emptyList())
            },
        )
        val request = BrowserRequest(page)
        val omitted = backend.record(request, source = "public").entries.single()
        assertEquals(DomOmission.NOT_APPROVED, omitted.omission)
        val recording: DomRecording = backend.record(request, source = "public", maxBytes = 3) { hop ->
            hop.url == page && hop.status == 200 && hop.contentType == "text/html" && hop.headers.isEmpty() &&
                hop.sha256 == "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        }
        assertTrue(recording.complete)
        assertEquals(1, recording.version)
        assertEquals("abc", recording.entries.single().body?.decodeToString())

        val offline = DomBackend(
            renderer = { url, html, _, _ -> RenderedDocument(html, url) },
            fetch = { error("Live request during replay") },
            allowUrl = { it == page },
        )
        val result = offline.replay(request = request, recording = recording)
        assertEquals("abc", result.html)
        assertEquals(200, result.navigation?.status)
        assertFailsWith<BrowserFailure> { offline.replay(request.copy(url = page + "/other"), recording) }
    }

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
            extract {
                assertEquals("Hallo", pageMetadata().title)
                titleText
            }
        }
        assertEquals("Hallo", title)

        val trace = backend.renderWithTrace(BrowserRequest(page).apply { actions { waitFor("title") } })
        assertTrue(trace.responses.single().isDocument)
        assertEquals(200, trace.responses.single().status)
        assertTrue(trace.scriptErrors.isEmpty())
    }

    @Test
    fun keepsCookiesAndResumesActionsAfterARedirect() = runTest {
        val origin = "https://shop.test"
        val start = "$origin/cart/start"
        val form = "$origin/quote?sku=a%2Fb"
        val total = "$origin/total"
        val requests = mutableListOf<Request>()
        val batches = mutableListOf<List<BrowserStep>>()
        val backend = DomBackend(
            renderer = { url, html, steps, services ->
                batches += steps
                assertEquals("", services.cookies())
                val next = if (url == form) ScriptNavigation("$total#price", completedSteps = 2) else null
                RenderedDocument(html, url, next)
            },
            fetch = { request ->
                requests += request
                if (request.url == start) {
                    SkrapeResponse(
                        "", SkrapeResponse.Status(302, "Found"), null,
                        mapOf(
                            "location" to listOf("../quote?sku=a%2Fb"),
                            "set-cookie" to listOf("cart=42; HttpOnly; Secure; Path=/"),
                        ),
                        cookies = emptyList(),
                    )
                } else {
                    SkrapeResponse(
                        "<output>501.90</output>", SkrapeResponse.Status(200, "OK"),
                        "text/html", emptyMap(), cookies = emptyList(),
                    )
                }
            },
        )
        val trace = backend.renderWithTrace(BrowserRequest(start).apply {
            headers = mapOf("Accept-Language" to "de")
            actions {
                fill("#zip", "01067")
                click("#submit")
                waitFor("output")
            }
        })

        assertEquals(listOf(start, form, total), requests.map { it.url })
        assertTrue(requests.all { !it.followRedirects && it.headers["Accept-Language"] == "de" })
        assertEquals(listOf(null, "cart=42", "cart=42"), requests.map { it.headers["Cookie"] })
        val wait = BrowserStep.WaitFor("output")
        assertEquals(
            listOf(listOf<BrowserStep>(BrowserStep.Fill("#zip", "01067"), BrowserStep.Click("#submit"), wait), listOf(wait)),
            batches,
        )
        assertEquals(listOf(302, 200, 200), trace.responses.map { it.status })
        assertEquals("$total#price", trace.snapshot.url)
        assertEquals(total, trace.snapshot.navigation?.responseUrl)
    }
}
