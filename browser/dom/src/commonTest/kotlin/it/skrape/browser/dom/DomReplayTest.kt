package it.skrape.browser.dom

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserStep
import it.skrape.browser.protocol.Destination
import it.skrape.browser.protocol.FetchOptions
import it.skrape.browser.protocol.ResourceRequest
import it.skrape.fetcher.Method
import it.skrape.fetcher.SkrapeResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runTest
import kotlin.test.*

private const val START = "https://shop.test/start"
private const val PAGE = "https://shop.test/offer"
private const val DATA = "https://shop.test/prices"

private fun reply(
    body: String = "approved",
    status: Int = 200,
    headers: Map<String, List<String>> = emptyMap(),
) = SkrapeResponse(body, SkrapeResponse.Status(status, "unrecorded"), "text/html", headers, cookies = emptyList())

private fun loader(vararg urls: String) = ScriptRenderer { url, html, _, services ->
    val prices = urls.map { services.resource(it) }
    RenderedDocument(html + prices.joinToString(), url)
}

class DomReplayTest {
    private val request = BrowserRequest(START)
    private var liveRequests = 0

    private fun offline(renderer: ScriptRenderer = loader(), allowUrl: (String) -> Boolean = { true }) = DomBackend(
        renderer = renderer,
        fetch = { liveRequests++; error("Live request") },
        allowUrl = allowUrl,
        configureNavigation = { error("Live navigation template") },
    )

    private suspend fun capture(vararg urls: String): DomRecording {
        var index = 0
        return DomBackend(loader(*urls), { hop ->
            when (hop.url) {
                START -> reply("", 302, mapOf("Location" to listOf("/offer")))
                PAGE -> reply("prices ", headers = mapOf("Content-Language" to listOf("de", "en")))
                else -> reply((++index).toString())
            }
        }).record(request, "offers") { true }
    }

    @Test
    fun consumesEveryRedirectAndRepeatedGetInOrderOncePerReplay() = runTest {
        val fixture = capture(DATA, DATA)
        val checked = mutableListOf<String>()
        val browser = offline(loader(DATA, DATA)) { checked.add(it) }
        repeat(2) {
            checked.clear()
            val result = browser.replay(request = request, recording = fixture)
            assertEquals("prices 1, 2", result.html)
            assertEquals(PAGE, result.url)
            assertEquals(listOf("content-language" to "de", "content-language" to "en"), result.navigation?.headers)
            assertEquals(listOf(START, PAGE, DATA, DATA), checked)
        }
        assertEquals(0, liveRequests)
    }

    @Test
    fun preservesScriptNavigationWhenAutomaticRedirectsWereDisabled() = runTest {
        val rendered = mutableListOf<String>()
        val renderer = ScriptRenderer { url, html, _, _ ->
            rendered += url
            val move = if (url == START) ScriptNavigation(PAGE, 0) else null
            RenderedDocument(html, url, move)
        }
        val browser = DomBackend(renderer, { hop ->
            if (hop.url == START) reply("first", 302, mapOf("Location" to listOf(PAGE))) else reply()
        }, configureNavigation = { followRedirects = false })
        val fixture = browser.record(request, "manual") { true }
        assertTrue(fixture.complete)
        assertEquals(listOf(START, PAGE), rendered)
        rendered.clear()
        assertEquals(PAGE, offline(renderer).replay(request, fixture).url)
        assertEquals(listOf(START, PAGE), rendered)
        assertEquals(0, liveRequests)
    }

    @Test
    fun rejectsMissingExtraReorderedAndWrongKindOfRequestsWithoutDisclosingUrls() = runTest {
        val fixture = capture(DATA, "$DATA/next")
        val secret = "$DATA?token=private"
        val attempts = listOf(
            loader(DATA), loader(secret), loader("$DATA/next", DATA), loader(DATA, "$DATA/next", DATA),
        )
        for (renderer in attempts) {
            val error = assertFailsWith<BrowserFailure> { offline(renderer).replay(request, fixture) }
            assertContains(error.message.orEmpty(), "hop")
            assertFalse("private" in error.message.orEmpty())
        }
        val asModule = ScriptRenderer { url, html, _, services ->
            (services as ResourceServices).loadResource(DATA, ResourceRequest(Destination.MODULE))
            RenderedDocument(html, url)
        }
        assertFailsWith<BrowserFailure> { offline(asModule).replay(request, fixture) }
        assertFailsWith<BrowserFailure> { offline().replay(request.copy(url = PAGE), fixture) }
        assertEquals(0, liveRequests)
    }

    @Test
    fun rejectsEveryOmissionAndAmbiguousRedirectBeforeRendering() = runTest {
        val browser = DomBackend(loader(DATA), { reply() })
        val denied = browser.record(request, "denied") { it.isDocument }
        val truncated = browser.record(request, "limited", maxBytes = 8) { true }
        val ambiguous = DomBackend(loader(), {
            if (it.url == START) reply("", 302, mapOf("location" to listOf(PAGE, DATA))) else reply()
        }).record(request, "ambiguous") { true }
        val missing = DomBackend(loader(), { reply("", 302) }).record(request, "missing") { true }
        val conflicting = DomBackend(loader(), {
            reply(headers = mapOf("Content-Type" to listOf("application/json")))
        }).record(request, "conflicting") { true }
        var started = false
        val replay = offline(ScriptRenderer { url, html, _, _ -> started = true; RenderedDocument(html, url) })
        for (fixture in listOf(denied, truncated, ambiguous, missing, conflicting)) {
            assertFailsWith<BrowserFailure> { replay.replay(request, fixture) }
        }
        assertFalse(started)
        assertEquals(0, liveRequests)
    }

    @Test
    fun doesNotWidenResourcePolicyOrIgnoreAnUnexpectedDeniedRequest() = runTest {
        val fixture = capture(DATA)
        assertFailsWith<BrowserFailure> { offline(loader(DATA)) { it != PAGE }.replay(request, fixture) }
        assertFailsWith<BrowserFailure> { offline(loader(DATA)) { it != DATA }.replay(request, fixture) }
        assertFailsWith<BrowserFailure> { offline(loader(DATA, "file:///private")).replay(request, fixture) }
        val browser = offline(loader(DATA)).withResourcePolicy(ResourcePolicy.BROWSER)
        assertFailsWith<BrowserFailure> { browser.replay(request, fixture) }
        val hidden = ScriptRenderer { url, html, _, services ->
            services.resource(DATA)
            assertFailsWith<BrowserFailure> { services.resource("https://elsewhere.test/") }
            RenderedDocument(html, url)
        }
        assertFailsWith<BrowserFailure> { offline(hidden).replay(request, fixture) }
        assertEquals(0, liveRequests)
    }

    @Test
    fun rechecksTheExternalGrantForEveryRedirectAndRefusesAnAttemptedPost() = runTest {
        val target = "https://cdn.test/data"
        val permitted = DomBackend(loader(DATA), { hop ->
            if (hop.url == DATA) reply("", 302, mapOf("location" to listOf(target))) else reply()
        }, allowExternalResource = { it == target })
        val fixture = permitted.record(request, "external") { true }
        assertTrue(fixture.complete)
        assertFailsWith<BrowserFailure> { offline(loader(DATA)).replay(request, fixture) }
        assertEquals(START, permitted.replay(request, fixture).url)

        val post = ScriptRenderer { url, html, _, services ->
            val write = ResourceRequest(Destination.FETCH, fetch = FetchOptions("POST", body = "private"))
            (services as ResourceServices).loadResource(DATA, write)
            RenderedDocument(html, url)
        }
        val error = assertFailsWith<BrowserFailure> { offline(post).replay(request, fixture) }
        assertEquals("DOM replay hop 2: resource denied", error.message)
        assertEquals(0, liveRequests)
    }

    @Test
    fun doesNotAcceptAnErroredPageOrEchoItsScriptDiagnostics() = runTest {
        val renderer = ScriptRenderer { url, html, _, _ ->
            RenderedDocument(html, url, scriptErrors = listOf("private"))
        }
        val error = assertFailsWith<BrowserFailure> { offline(renderer).replay(request, capture()) }
        assertEquals("DOM replay hop 2: script failed", error.message)
    }

    @Test
    fun cannotSwallowAnExtraGetAtTheSessionLimit() = runTest {
        val urls = Array(MAX_SESSION_REQUESTS - 1) { DATA }
        val fixture = DomBackend(loader(*urls), { reply() }).record(request, "full") { true }
        assertEquals(MAX_SESSION_REQUESTS, fixture.entries.size)
        assertTrue(fixture.complete)
        val renderer = ScriptRenderer { url, html, _, services ->
            urls.forEach { services.resource(it) }
            assertFailsWith<BrowserFailure> { services.resource(DATA) }
            RenderedDocument(html, url)
        }
        assertFailsWith<BrowserFailure> { offline(renderer).replay(request, fixture) }
        assertEquals(0, liveRequests)
    }

    @Test
    fun classifiesAndRendersTheSameSnapshotOfCallerSteps() = runTest {
        val first = BrowserStep.WaitFor("body")
        var reads = 0
        val changing = object : AbstractList<BrowserStep>() {
            override val size = 1
            override fun get(index: Int): BrowserStep =
                if (reads++ == 0) first else BrowserStep.Click("button")
        }
        val renderer = ScriptRenderer { url, html, steps, _ ->
            assertEquals(first, steps.single())
            RenderedDocument(html, url)
        }
        val recording = DomBackend(renderer, { reply() }).record(request.copy(steps = changing), "stable") { true }
        assertEquals(1, reads)
        assertEquals(START, offline().replay(request, recording).url)
    }

    @Test
    fun refusesSessionStateProxyCredentialsAndMutatingActions() = runTest {
        val fixture = capture()
        val withCookies = ScriptRenderer { url, html, _, services ->
            assertEquals("", services.cookies())
            services.setCookie("session=private")
            RenderedDocument(html, url)
        }
        assertFailsWith<BrowserFailure> { offline(withCookies).replay(request, fixture) }
        val privateInputs = listOf(
            request.copy(proxyProfile = "private"),
            request.copy(headers = mapOf("Authorization" to "private")),
            request.copy(steps = listOf(BrowserStep.JavaScript("private"))),
            request.copy(steps = listOf(BrowserStep.Click("button"))),
        )
        for (input in privateInputs) {
            val error = assertFailsWith<BrowserFailure> { offline().replay(input, fixture) }
            assertFalse("private" in error.message.orEmpty())
        }
        assertEquals(0, liveRequests)
    }

    @Test
    fun rejectsLateCorruptionUnsupportedVersionsAndRearrangedRepeatedGetsBeforeTheFirstScript() = runTest {
        val fixture = capture(DATA, DATA)
        val entries = fixture.entries
        val altered = RecordedContent(DATA, "text/plain", emptyMap(), "one".encodeToByteArray(), false)
        val replacement = DomRecordedHop(Method.GET, false, 200, null, altered, entries.last().slot)
        altered.bytes[0] = 0
        fun manifest(hops: List<DomRecordedHop>, version: Int = 1) =
            DomRecording(
                "test", fixture.capturedAt, fixture.policy, hops, false, true, fixture.followRedirects, version,
            )

        var scripts = 0
        val browser = offline(ScriptRenderer { url, html, _, _ ->
            scripts++
            RenderedDocument(html, url)
        })
        val damaged = manifest(entries.dropLast(1) + replacement)
        val error = assertFailsWith<BrowserFailure> { browser.replay(request, damaged) }
        assertEquals("DOM replay hop 4: altered response", error.message)
        val reordered = manifest(entries.take(2) + entries.takeLast(2).reversed())
        assertFailsWith<BrowserFailure> { browser.replay(request, reordered) }
        assertFailsWith<BrowserFailure> { browser.replay(request, manifest(entries, version = 2)) }
        assertFailsWith<BrowserFailure> { browser.replay(request, manifest(emptyList())) }
        assertEquals(0, scripts)
    }

    @Test
    fun rejectsWriteEnabledSessionsAndActivationsEvenWithOnlyApprovedGets() = runTest {
        val browser = DomBackend(loader(), { reply() })
        val mutating = request.copy(steps = listOf(BrowserStep.Fill("input", "private")))
        val active = browser.record(mutating, "active") { true }
        assertTrue(active.complete)
        assertFailsWith<BrowserFailure> { offline().replay(request, active) }
        val policy = ResourcePolicy.BROWSER_WITH_REQUESTS
        val writable = browser.withResourcePolicy(policy).record(request, "writes") { true }
        assertFailsWith<BrowserFailure> { offline().withResourcePolicy(policy).replay(request, writable) }
        assertEquals(0, liveRequests)
    }

    @Test
    fun preservesBinaryBytesAndErrorsReadableToBrowserModeFetch() = runTest {
        val bytes = byteArrayOf(0, -1, 21)
        val reader = ScriptRenderer { url, html, _, services ->
            val resource = assertNotNull((services as ResourceServices).loadResource(DATA))
            assertContentEquals(bytes, resource.binaryBody)
            assertEquals(404, resource.response.status.code)
            RenderedDocument(html, url)
        }
        val browser = DomBackend(reader, {
            if (it.url == START) reply() else SkrapeResponse.binary(
                bytes, SkrapeResponse.Status(404, ""), "application/octet-stream", emptyMap(), cookies = emptyList(),
            )
        }).withResourcePolicy(ResourcePolicy.BROWSER)
        val fixture = browser.record(request, "binary") { true }
        val result = offline(reader).withResourcePolicy(ResourcePolicy.BROWSER).replay(request, fixture)
        assertEquals("approved", result.html)
        assertEquals(0, liveRequests)
    }

    @Test
    fun propagatesCancellationAndStartsTheNextReplayAtTheFirstEntry() = runTest {
        val fixture = capture()
        val started = CompletableDeferred<Unit>()
        val browser = offline(ScriptRenderer { _, _, _, _ ->
            started.complete(Unit)
            awaitCancellation()
        })
        val replay = async { browser.replay(request, fixture) }
        started.await()
        replay.cancelAndJoin()
        assertTrue(replay.isCancelled)
        assertEquals(PAGE, offline().replay(request, fixture).url)
        assertEquals(0, liveRequests)
    }
}
