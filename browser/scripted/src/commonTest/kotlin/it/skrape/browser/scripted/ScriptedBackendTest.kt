package it.skrape.browser.scripted

import io.ktor.http.Url
import it.skrape.browser.*
import it.skrape.fetcher.Method
import it.skrape.fetcher.Request
import it.skrape.fetcher.SkrapeResponse
import kotlinx.coroutines.test.runTest
import kotlin.test.*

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

class ScriptedBackendTest {
    @Test
    fun redirectsRespectMethodAndBody() = runTest {
        for (code in listOf(301, 302, 303, 307, 308)) {
            val requests = mutableListOf<Request>()
            val browser = ScriptedBackend(passthrough, { hop ->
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
        val post = ScriptedBackend(passthrough, redirect) {
            method = Method.POST
            body = "private"
        }
        assertFailsWith<BrowserFailure> { post.render(BrowserRequest(START)) }
        val restricted = ScriptedBackend(passthrough, redirect, allowUrl = { it == START })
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
        ScriptedBackend(renderer, {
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
        val browser = ScriptedBackend(renderer, {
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
    fun renderHtmlNeverFetchesAndHasAnIndependentCookieJar() = runTest {
        val renderer = ScriptRenderer { url, html, _, services ->
            assertNull(services.resource(url))
            assertEquals("", services.cookies())
            services.setCookie("key=value")
            assertEquals("key=value", services.cookies())
            RenderedDocument(html, url)
        }
        val browser = ScriptedBackend(renderer, { error("Network forbidden") })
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
            val browser = ScriptedBackend({ _, _, _, _ -> result }, { reply() })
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
        val snapshot = ScriptedBackend(renderer, { reply() }).render(request)
        assertNull(snapshot.navigation)
        assertEquals("$destination?view=two", snapshot.url)
    }

    @Test
    fun noScriptsOnNonHtmlResponses() = runTest {
        val browser = ScriptedBackend({ _, _, _, _ -> error("Unexpected script evaluation") }, {
            reply(type = "text/plain")
        })
        assertEquals("response", browser.render(BrowserRequest(START)).html)
        assertFailsWith<BrowserFailure> {
            browser.render(BrowserRequest(START, listOf(BrowserStep.JavaScript("run()"))))
        }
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
        jar.store(page, "local=here")
        assertEquals("local=here; token=root", jar.header(page))
        assertEquals("local=here", jar.header(page, script = true))
        assertEquals("token=root", jar.header(Url("https://one.test/folders")))
        assertEquals("", jar.header(Url("http://one.test/")))
        assertEquals("", jar.header(Url(OTHER)))
        jar.store(page, "local=gone; Max-Age=0")
        assertEquals("", jar.header(page, script = true))
    }
}
