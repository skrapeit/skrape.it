package it.skrape.browser.dom

import io.ktor.http.Url
import it.skrape.browser.*
import it.skrape.fetcher.Method
import it.skrape.fetcher.Request
import it.skrape.fetcher.SkrapeResponse
import kotlinx.coroutines.test.runTest
import kotlin.test.*
import kotlin.time.Duration

private const val START = "https://one.test/folder/index?secret=true"
private const val OTHER = "https://two.test/page"
private val passthrough = ScriptRenderer { url, html, _, _ -> RenderedDocument(html, url) }

private fun reply(status: Int = 200, location: String? = null, type: String = "text/html") = SkrapeResponse(
    "response",
    SkrapeResponse.Status(status, "status"),
    type,
    location?.let { mapOf("Location" to listOf(it)) }.orEmpty(),
    cookies = emptyList(),
)

class DomBackendTest {
    @Test
    fun requestHeadersOverrideDefaultsIgnoringCaseAndStayOnOrigin() = runTest {
        val requests = mutableListOf<Request>()
        val browser = DomBackend(passthrough, { hop ->
            requests += hop
            if (hop.url == START) reply(302, OTHER) else reply()
        }) {
            headers = mapOf("Authorization" to "default")
            userAgent = "custom"
        }
        browser.render(BrowserRequest(START, headers = mapOf("authorization" to "request")))
        assertEquals(mapOf("authorization" to "request"), requests.first().headers)
        assertEquals("custom", requests.first().userAgent)
        assertTrue(requests.last().headers.isEmpty())
        assertEquals(Request().userAgent, requests.last().userAgent)
    }

    @Test
    fun fragmentsBelongToTheDocumentButNeverReachTheTransport() = runTest {
        val hits = mutableListOf<String>()
        val browser = DomBackend(passthrough, {
            hits += it.url
            if (it.url == START) reply(302, "/next#target") else reply()
        })
        val result = browser.render(BrowserRequest("$START#original"))
        assertEquals(listOf(START, "https://one.test/next"), hits)
        assertEquals("https://one.test/next#target", result.url)
        assertEquals("https://one.test/next", result.navigation?.responseUrl)
    }

    @Test
    fun renderedDocumentsKeepASnapshotOfPageErrors() {
        val errors = mutableListOf("first")
        val document = RenderedDocument("", START, scriptErrors = errors)
        errors.clear()
        assertEquals(listOf("first"), document.scriptErrors)
    }

    @Test
    fun redirectsResolveParentSegmentsBeforeCheckingTheDestination() = runTest {
        val destination = "https://one.test/products/42?page=2"
        val checked = mutableListOf<String>()
        val browser = DomBackend(passthrough, { hop ->
            if (hop.url == START) reply(302, "../products/./42?page=2") else reply()
        }, allowUrl = { checked.add(it) })
        val result = browser.render(BrowserRequest("$START#details"))
        assertEquals(listOf(START, destination), checked)
        assertEquals("$destination#details", result.url)
    }

    @Test
    fun dotSegmentsStayWithinTheRootAndPreserveEncodedPathData() {
        val root = "https://one.test/"
        assertEquals("${root}a/", address("${root}a/.").networkUrl)
        assertEquals(root, address("${root}../../a/..").networkUrl)
        assertEquals("${root}a%2Fb//", address("${root}a%2Fb//dir/%2e%2E").networkUrl)
        assertEquals("${root}.well-known?next=/../", address("${root}.well-known?next=/../").networkUrl)
    }

    @Test
    fun redirectsPreserveRepeatedParametersAndFlagsInOrder() = runTest {
        val query = "sort=price&flag&dir=desc&sort=name&flag"
        val start = "https://one.test/search?$query"
        val destination = "https://one.test/results?$query"
        val hits = mutableListOf<String>()
        val browser = DomBackend(passthrough, { hop ->
            hits += hop.url
            when (hits.size) {
                1 -> reply(302, "#results")
                2 -> reply(302, "/results?$query")
                else -> reply()
            }
        })
        val result = browser.render(BrowserRequest(start))
        assertEquals(listOf(start, start, destination), hits)
        assertEquals("$destination#results", result.url)
    }

    @Test
    fun stopsRedirectLoopsBeforeExhaustingTheRequestBudget() = runTest {
        var calls = 0
        val browser = DomBackend(passthrough, {
            calls++
            reply(302, START)
        })
        val error = assertFailsWith<BrowserFailure> { browser.render(BrowserRequest(START)) }
        assertEquals("Redirect limit exceeded", error.message)
        assertEquals(10, calls)
    }

    @Test
    fun invalidInlineTimeoutIsACallerError() = runTest {
        val browser = DomBackend(passthrough, { error("Offline") })
        assertFailsWith<IllegalArgumentException> { browser.renderHtml("", Duration.ZERO) }
    }

    @Test
    fun redirectsRespectMethodAndBody() = runTest {
        for (code in listOf(301, 302, 303, 307, 308)) {
            val requests = mutableListOf<Request>()
            val browser = DomBackend(passthrough, { hop ->
                requests += hop
                if (requests.size == 1) reply(code, "next") else reply()
            }) {
                method = Method.POST
                body = "data"
                headers = mapOf("Content-Type" to "text/plain")
            }
            val snapshot = browser.render(BrowserRequest(START))
            assertEquals("https://one.test/folder/next", snapshot.url)
            assertEquals(2, requests.size)
            assertTrue(requests.none { it.followRedirects })
            val preserve = code == 307 || code == 308
            assertEquals(if (preserve) Method.POST else Method.GET, requests.last().method)
            assertEquals(if (preserve) "data" else null, requests.last().body)
            assertEquals(preserve, "Content-Type" in requests.last().headers)
        }
    }

    @Test
    fun redirectsCannotForwardRequestBodiesOrBypassTheUrlPolicy() = runTest {
        val hits = mutableListOf<String>()
        val redirect: suspend (Request) -> SkrapeResponse = {
            hits += it.url
            reply(307, OTHER)
        }
        val post = DomBackend(passthrough, redirect) {
            method = Method.POST
            body = "private"
        }
        assertFailsWith<BrowserFailure> { post.render(BrowserRequest(START)) }
        val restricted = DomBackend(passthrough, redirect, allowUrl = { it == START })
        assertFailsWith<BrowserFailure> { restricted.render(BrowserRequest(START)) }
        assertEquals(listOf(START, START), hits)
    }

    @Test
    fun resourceRedirectsAreCheckedBeforeFetching() = runTest {
        val hits = mutableListOf<String>()
        val renderer = ScriptRenderer { url, html, _, services ->
            assertNull(services.resource("file:///private"))
            assertNull(services.resource(OTHER))
            assertFailsWith<BrowserFailure> { services.resource("https://one.test/app.js") }
            RenderedDocument(html, url)
        }
        DomBackend(renderer, {
            hits += it.url
            if (it.url == START) reply() else reply(302, OTHER)
        }).render(BrowserRequest(START))
        assertEquals(listOf(START, "https://one.test/app.js"), hits)
    }

    @Test
    fun optInResourceGetsNoCredentials() = runTest {
        val renderer = ScriptRenderer { url, html, _, services ->
            assertEquals("response", services.resource(OTHER))
            RenderedDocument(html, url)
        }
        val browser = DomBackend(renderer, {
            if (it.url == OTHER) {
                assertTrue(it.headers.isEmpty())
                assertTrue(it.cookies.isEmpty())
            }
            reply()
        }, allowExternalResource = { it == OTHER }) {
            cookies = mapOf("sid" to "secret")
            headers = mapOf("Authorization" to "secret")
        }
        browser.render(BrowserRequest(START))
    }

    @Test
    fun tracesOnlyAcceptedHopsOfTheCurrentRender() = runTest {
        val renderer = ScriptRenderer { url, html, _, services ->
            assertNull(services.resource(OTHER))
            assertEquals("response", services.resource("https://one.test/data"))
            RenderedDocument(html, url, scriptErrors = listOf("message"))
        }
        val browser = DomBackend(renderer, { hop ->
            when (hop.url) {
                START -> reply(302, "/home")
                "https://one.test/home" -> reply()
                "https://one.test/data" -> reply(type = "application/json")
                else -> error("Unexpected request")
            }
        })
        repeat(2) {
            val trace = browser.renderWithTrace(BrowserRequest(START))
            assertEquals("https://one.test/home", trace.snapshot.url)
            assertEquals(listOf(302, 200, 200), trace.responses.map(DomResponse::status))
            assertEquals(listOf(true, true, false), trace.responses.map(DomResponse::isDocument))
            assertEquals("application/json", trace.responses.last().contentType)
            assertEquals(listOf("message"), trace.scriptErrors)
            assertFalse(trace.responses.first().toString().contains("secret"))
        }
    }

    @Test
    fun renderHtmlNeverFetchesAndHasAnIndependentCookieJar() = runTest {
        val renderer = ScriptRenderer { url, html, _, services ->
            assertNull(services.resource(url))
            assertEquals("", services.cookies())
            services.setCookie("key=value")
            assertEquals("key=value", services.cookies())
            RenderedDocument(html, url)
        }
        val browser = DomBackend(renderer, { error("Network forbidden") })
        repeat(2) { assertEquals("body", browser.renderHtml("body")) }
    }

    @Test
    fun rendererCannotForgeAnOriginOrReplayActions() = runTest {
        val request = BrowserRequest(START, listOf(BrowserStep.Click("a")))
        for (result in listOf(
            RenderedDocument("", OTHER),
            RenderedDocument("", START, ScriptNavigation(OTHER, 1)),
            RenderedDocument("", START, ScriptNavigation(START, 0)),
            RenderedDocument("", START, ScriptNavigation(START, 2)),
        )) {
            val browser = DomBackend({ _, _, _, _ -> result }, { reply() })
            assertFailsWith<BrowserFailure> { browser.render(request) }
        }
    }

    @Test
    fun resumesWithUnconsumedActionsAndDropsStaleMetadataAfterPushState() = runTest {
        val destination = "https://one.test/next"
        val remaining = BrowserStep.WaitFor("body")
        val renderer = ScriptRenderer { url, html, steps, _ ->
            if (url == START) {
                RenderedDocument(html, url, ScriptNavigation(destination, 1))
            } else {
                assertEquals(destination, url)
                assertEquals(listOf<BrowserStep>(remaining), steps)
                RenderedDocument(html, "$url?view=two")
            }
        }
        val request = BrowserRequest(START, listOf(BrowserStep.Click("a"), remaining))
        val snapshot = DomBackend(renderer, { reply() }).render(request)
        assertNull(snapshot.navigation)
        assertEquals("$destination?view=two", snapshot.url)
    }

    @Test
    fun noScriptsOnNonHtmlResponses() = runTest {
        val browser = DomBackend({ _, _, _, _ -> error("Unexpected script evaluation") }, {
            reply(type = "text/plain")
        })
        assertEquals("response", browser.render(BrowserRequest(START)).html)
        assertFailsWith<BrowserFailure> {
            browser.render(BrowserRequest(START, listOf(BrowserStep.JavaScript("run()"))))
        }
    }

    @Test
    fun cookieMaxAgeTakesPrecedenceAndMalformedExpiryFallsBackToSession() {
        val jar = SessionCookies()
        val page = Url(START)
        val past = "Wed, 21 Oct 2015 07:28:00 GMT"
        jar.store(page, "old=gone; Expires=$past")
        jar.store(page, "valid=yes; Expires=$past; Max-Age=3600")
        jar.store(page, "session=here; Expires=invalid")
        assertEquals("valid=yes; session=here", jar.header(page))
    }

    @Test
    fun checksEachResourceDestinationOnceAndPropagatesTransportErrors() = runTest {
        val checked = mutableListOf<String>()
        val script = "https://one.test/folder/app.js"
        val renderer = ScriptRenderer { url, html, _, services ->
            val invalid = listOf("one.test:99999/", "one.test\\other", "u@one.test", "%31.test", ":443", "/x", "a b")
            for (host in invalid) {
                assertNull(services.resource("https://$host"), host)
            }
            assertNull(services.resource("$script#fragment"))
            services.resource(OTHER)
            RenderedDocument(html, url)
        }
        val browser = DomBackend(renderer, { hop ->
            when (hop.url) {
                START -> reply()
                script -> reply(302, "/missing")
                OTHER -> error("Transport unavailable")
                else -> reply(404)
            }
        }, allowUrl = { checked.add(it) }, allowExternalResource = { it == OTHER })
        val failure = assertFailsWith<BrowserFailure> { browser.render(BrowserRequest(START)) }
        assertEquals("Transport unavailable", failure.cause?.message)
        assertEquals(listOf(START, script, "https://one.test/missing", OTHER), checked)
    }

    @Test
    fun cookiePathExpiryAndHttpOnly() {
        val jar = SessionCookies()
        val page = Url(START)
        jar.store(page, "token=root; Secure; HttpOnly; Path=/")
        jar.store(page, "token=overwrite; Path=/", script = true)
        jar.store(page, "hidden=secret; HttpOnly", script = true)
        jar.store(page, "foreign=x; Domain=two.test")
        jar.store(page, "bad name=invalid")
        jar.store(page, "bad=one\ntwo")
        jar.store(page, "large=" + "a".repeat(4096))
        jar.store(page, "local=here; Path=relative")
        assertEquals("local=here; token=root", jar.header(page))
        assertEquals("local=here", jar.header(page, script = true))
        assertEquals("token=root", jar.header(Url("https://one.test/folders")))
        assertEquals("", jar.header(Url("http://one.test/")))
        assertEquals("", jar.header(Url(OTHER)))
        jar.store(page, "local=gone; Max-Age=0")
        assertEquals("", jar.header(page, script = true))
    }
}
