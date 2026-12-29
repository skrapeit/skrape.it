package it.skrape.browser.dom

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.ProxyCapabilities
import it.skrape.browser.protocol.Destination
import it.skrape.browser.protocol.FetchOptions
import it.skrape.browser.protocol.ResourceRequest
import it.skrape.fetcher.Method
import it.skrape.fetcher.SkrapeResponse
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class ResourceSkipTest {
    private val page = "https://shop.test/offer"
    private val asset = "https://shop.test/price.js"
    private val request = BrowserRequest(page)
    private val script = ResourceRequest(Destination.SCRIPT)

    private fun response(
        body: String = "loading",
        status: Int = 200,
        headers: Map<String, List<String>> = emptyMap(),
    ) = SkrapeResponse(body, SkrapeResponse.Status(status, "test"), "text/html", headers, cookies = emptyList())

    private fun renderer(source: String = asset) = ScriptRenderer { url, html, _, services ->
        val result = (services as ResourceServices).loadResource(source, script)
        RenderedDocument(result?.response?.body ?: html, url)
    }

    @Test
    fun boundsTheCopiedRulesInUtf8AndKeepsInvalidUrlsPrivate() {
        val backend = DomBackend(renderer(), { error("unexpected transport") })
        val urls = (1..32).map { "$asset?v=$it" }.toSet()
        backend.withSkippedResources(urls)
        assertFailsWith<IllegalArgumentException> { backend.withSkippedResources(urls + page) }

        val limit = "$asset?q=é".padEnd(2047, 'a')
        backend.withSkippedResources(setOf(limit, "http://cdn.test/style.css", "https://[::1]:8080/"))
        for (invalid in listOf(
            limit + "a", "", "/relative", "//shop.test/a.js", "data:text/plain,abc", "https:///empty",
            "https://name:secret@shop.test/", "http://@shop.test/", "$asset#", "$asset#secret", "$asset bad",
            "https://shop.test:bad/", "https://[abc]/", "https://[::1::1]/", "$asset\u007F",
            "https://shop.test:65536/", "https://[::1/", "https://shop.test]/",
        )) {
            val failure = assertFailsWith<IllegalArgumentException> { backend.withSkippedResources(setOf(invalid)) }
            assertFalse("secret" in failure.message.orEmpty())
        }
    }

    @Test
    fun exactQueryRulesSurviveBackendCopiesAndResetWithoutChangingTheOriginal() = runTest {
        val selected = "$asset?v=2&v=1"
        val calls = mutableListOf<String>()
        val backend = DomBackend(renderer(selected), {
            calls += it.url
            response(if (it.url == page) "loading" else "€42")
        })
        val urls = mutableSetOf(selected)
        val filtered = backend.withSkippedResources(urls).withResourcePolicy(ResourcePolicy.BROWSER).withRenderer { it }
        urls.clear()
        val trace = filtered.renderWithTrace(request)
        assertEquals("loading", trace.snapshot.html)
        assertEquals(page, trace.responses.single().url)
        assertEquals(listOf(page), calls)

        assertEquals("€42", backend.render(request).html)
        assertEquals("€42", filtered.withSkippedResources(emptySet()).render(request).html)
        assertEquals("€42", filtered.withSkippedResources(setOf("$asset?v=1&v=2", asset)).render(request).html)
        assertEquals(listOf(page, page, selected, page, selected, page, selected), calls)
    }

    @Test
    fun leavesTheDocumentDataRequestsAndWritesAtTheSameUrlAlone() = runTest {
        val backend = DomBackend(
            renderer = { url, html, _, services ->
                val resources = services as ResourceServices
                for (destination in listOf(Destination.SCRIPT, Destination.MODULE, Destination.STYLE)) {
                    assertNull(resources.loadResource(page, ResourceRequest(destination)))
                }
                assertEquals("loading", services.resource(page))
                val post = ResourceRequest(Destination.FETCH, fetch = FetchOptions("POST", body = "data"))
                assertNotNull(resources.loadResource(page, post))
                RenderedDocument(html, url)
            },
            fetch = { response() },
        ).withResourcePolicy(ResourcePolicy.BROWSER_WITH_REQUESTS).withSkippedResources(setOf(page))
        val trace = backend.renderWithTrace(request)
        assertEquals(listOf(true, false, false), trace.responses.map { it.isDocument })
        assertEquals(listOf(Method.GET, Method.GET, Method.POST), trace.responses.map { it.method })
    }

    @Test
    fun checksRedirectDestinationsBeforeSkippingAndKeepsEarlierResponses() = runTest {
        val target = "https://cdn.test/app.js"
        val checked = mutableListOf<String>()
        val grants = mutableListOf<String>()
        var permit = false
        val backend = DomBackend(
            renderer = renderer(),
            fetch = {
                when (it.url) {
                    page -> response()
                    asset -> response(status = 302, headers = mapOf("Location" to listOf(target)))
                    else -> fail("skipped redirect reached transport")
                }
            },
            allowUrl = { checked.add(it) },
            allowExternalResource = {
                grants += it
                permit
            },
        ).withSkippedResources(setOf(target))
        val denied = assertFailsWith<BrowserFailure> { backend.render(request) }
        assertContains(denied.message.orEmpty(), "Redirect destination denied")
        permit = true
        val trace = backend.renderWithTrace(request)
        assertEquals(listOf(page, asset, target, page, asset, target), checked)
        assertEquals(listOf(target, target), grants)
        assertEquals(listOf(200, 302), trace.responses.map { it.status })
    }

    @Test
    fun dropsCredentialsAndChecksCorsOnTheHopBeforeASkippedRedirect() = runTest {
        val source = "https://cdn.test/start"
        val checked = mutableListOf<String>()
        var grant = "https://other.test"
        val backend = DomBackend(
            renderer = renderer(source),
            fetch = {
                if (it.url == page) {
                    response(headers = mapOf("Set-Cookie" to listOf("id=private")))
                } else {
                    assertEquals(source, it.url)
                    assertTrue(it.cookies.isEmpty())
                    assertEquals(mapOf("Origin" to "https://shop.test"), it.headers)
                    response(status = 302, headers = mapOf(
                        "Location" to listOf(asset),
                        "Access-Control-Allow-Origin" to listOf(grant),
                    ))
                }
            },
            allowUrl = { checked.add(it) },
        ) {
            headers = mapOf("Authorization" to "private")
            cookies = mapOf("token" to "private")
        }.withResourcePolicy(ResourcePolicy.BROWSER).withSkippedResources(setOf(asset))
        backend.render(request)
        assertEquals(listOf(page, source), checked)
        checked.clear()
        grant = "https://shop.test"
        backend.render(request)
        assertEquals(listOf(page, source, asset), checked)
    }

    @Test
    fun respectsDocumentPolicyAndNeverConcealsAProxyConflict() = runTest {
        val target = "https://gateway.test/app.js"
        val checked = mutableListOf<String>()
        var headers = mapOf("Content-Security-Policy" to listOf("script-src 'none'"))
        val backend = DomBackend(
            renderer = renderer(target),
            fetch = {
                assertEquals(page, it.url)
                response(headers = headers)
            },
            allowUrl = { checked.add(it) },
            proxy = ProxyCapabilities(http = true),
        ).withResourcePolicy(ResourcePolicy.BROWSER).withSkippedResources(setOf(target))
        val proxied = BrowserRequest(page).apply { proxy = "http://gateway.test:443" }
        backend.render(proxied)
        assertEquals(listOf(page), checked)
        headers = emptyMap()
        val denied = assertFailsWith<BrowserFailure> { backend.render(proxied) }
        assertContains(denied.message.orEmpty(), "proxy")
        assertEquals(listOf(page, page, target), checked)
    }

    @Test
    fun skippedRequestsStillCountTowardsTheRenderLimit() = runTest {
        val backend = DomBackend(
            renderer = { url, html, _, services ->
                val resources = services as ResourceServices
                repeat(MAX_SESSION_REQUESTS) { resources.loadResource(asset, script) }
                RenderedDocument(html, url)
            },
            fetch = {
                assertEquals(page, it.url)
                response()
            },
        ).withSkippedResources(setOf(asset))
        val failure = assertFailsWith<BrowserFailure> { backend.render(request) }
        assertContains(failure.message.orEmpty(), "Request limit exceeded")
    }

    @Test
    fun skipsLeaveAnOmissionAndConflictingReplaysFailBeforeRunningAnyScript() = runTest {
        val backend = DomBackend(renderer(), { response() })
        val full = backend.record(request, "full") { true }
        assertTrue(full.complete)
        val filtered = backend.withSkippedResources(setOf(asset))
        val offered = mutableListOf<String?>()
        val partial = filtered.record(request, "partial") { offered.add(it.url) }
        assertEquals(listOf<String?>(page), offered)
        assertFalse(partial.complete)
        val skipped = partial.entries.last()
        assertEquals(DomOmission.DENIED, skipped.omission)
        assertNull(skipped.url)
        assertNull(skipped.method)
        assertNull(skipped.body)

        val offline = DomBackend(
            renderer = { _, _, _, _ -> fail("incompatible recording reached renderer") },
            fetch = { fail("unexpected transport") },
        )
        assertFailsWith<BrowserFailure> { offline.replay(request, partial) }
        assertFailsWith<BrowserFailure> { offline.withSkippedResources(setOf(asset)).replay(request, full) }
    }

    @Test
    fun anExtraSkippedRequestCannotBeHiddenByTheReplayRenderer() = runTest {
        val backend = DomBackend(
            renderer = { url, html, _, _ -> RenderedDocument(html, url) },
            fetch = { response() },
        )
        val fixture = backend.record(request, "page") { true }
        assertTrue(fixture.complete)
        val offline = backend.withSkippedResources(setOf(asset)).withRenderer {
            ScriptRenderer { url, html, _, services ->
                assertFailsWith<BrowserFailure> { (services as ResourceServices).loadResource(asset, script) }
                RenderedDocument(html, url)
            }
        }
        val failure = assertFailsWith<BrowserFailure> { offline.replay(request, fixture) }
        assertContains(failure.message.orEmpty(), "unconsumed recording")
    }
}
