package it.skrape.browser.dom

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.protocol.Destination
import it.skrape.browser.protocol.RequestMode
import it.skrape.browser.protocol.ResourceRequest
import it.skrape.fetcher.Method
import it.skrape.fetcher.SkrapeResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runTest
import kotlin.test.*

private const val PAGE = "https://shop.test/page"
private const val DATA = "https://shop.test/data"

private fun response(
    body: String = "abc",
    status: Int = 200,
    headers: Map<String, List<String>> = emptyMap(),
) = SkrapeResponse(body, SkrapeResponse.Status(status, "private"), "text/html", headers, cookies = emptyList())

private fun loads(vararg urls: String) = ScriptRenderer { url, html, _, services ->
    for (resource in urls) services.resource(resource)
    RenderedDocument(html, url)
}

class DomRecordingTest {
    @Test
    fun keepsOrderedRedirectsDuplicateReadsRepeatedHeadersAndOriginalBinaryBytes() = runTest {
        val hits = mutableListOf<String>()
        val payload = byteArrayOf(0, -1, 42)
        val backend = DomBackend(loads(DATA, DATA), { request ->
            hits += request.url
            assertFalse(request.followRedirects)
            when (hits.size) {
                1 -> response("", 302, mapOf("Location" to listOf("/final")))
                2 -> response(headers = mapOf(
                    "Content-Language" to listOf("en", "de"),
                    "content-language" to listOf("fr"),
                    "X-Secret" to listOf("secret"),
                ))
                3 -> SkrapeResponse.binary(
                    payload, SkrapeResponse.Status(201, "Created"), "application/octet-stream",
                    emptyMap(), cookies = emptyList(),
                )
                else -> response("later")
            }
        })
        val recording = backend.record(BrowserRequest(PAGE), "shop.1") { true }
        assertEquals(1, recording.version)
        assertEquals("shop.1", recording.source)
        assertTrue(recording.complete)
        assertEquals(listOf(PAGE, "https://shop.test/final", DATA, DATA), hits)
        val entries = recording.entries
        assertEquals(hits, entries.map { it.url })
        assertTrue(entries.all { it.method == Method.GET })
        assertEquals(listOf(true, true, false, false), entries.map { it.isDocument })
        assertEquals(listOf(302, 200, 201, 200), entries.map { it.status })
        assertEquals(listOf("/final"), entries.first().headers["location"])
        val page = entries[1]
        assertEquals(mapOf("content-language" to listOf("en", "de", "fr")), page.headers)
        assertEquals("text/html", page.contentType)
        assertFalse(page.exactBytes)
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", page.sha256)
        assertTrue(entries[2].exactBytes)
        assertContentEquals(payload, entries[2].body)
        checkNotNull(entries[2].body).fill(0)
        assertContentEquals(payload, entries[2].body)
        assertEquals("later", entries.last().body?.decodeToString())
    }

    @Test
    fun retainsNothingWithoutApprovalAndNeverIncludesTheRenderedSnapshot() = runTest {
        val backend = DomBackend(loads(DATA), { response("private body") })
        val recording = backend.record(BrowserRequest(PAGE), "shop")
        assertFalse(recording.complete)
        assertEquals(2, recording.entries.size)
        recording.entries.forEach { it.assertOmitted(DomOmission.NOT_APPROVED) }
        val onlyData = backend.record(BrowserRequest(PAGE), "shop") { it.url == DATA }
        onlyData.entries.first().assertOmitted(DomOmission.NOT_APPROVED)
        assertEquals("private body", onlyData.entries.last().body?.decodeToString())
    }

    @Test
    fun skipsSensitiveUrlsRequestsAndResponsesEvenWithBlanketApproval() = runTest {
        val secret = "$DATA?token=private"
        val backend = DomBackend(loads(secret), { response("private") })
        val entries = backend.record(BrowserRequest(PAGE), "shop") { it.url == PAGE }.entries
        entries.last().assertOmitted(DomOmission.SENSITIVE)
        val authenticated = BrowserRequest(PAGE, headers = mapOf("Authorization" to "Bearer private"))
        backend.record(authenticated, "shop") { fail("unexpected approval") }.entries.forEach {
            it.assertOmitted(DomOmission.SENSITIVE)
        }
        val setsCookie = DomBackend(loads(), {
            response(headers = mapOf("sEt-cOokie" to listOf("sid=private")))
        })
        setsCookie.record(BrowserRequest(PAGE), "shop") { true }.entries.single()
            .assertOmitted(DomOmission.SENSITIVE)
    }

    @Test
    fun skipsSensitiveRedirectsAndUnapprovedPageTextWithoutChangingTheTrace() = runTest {
        val backend = DomBackend(loads(), {
            if (it.url == PAGE) response("", 302, mapOf("Location" to listOf("/item?key=private")))
            else response("private body")
        })
        val request = BrowserRequest(PAGE)
        val result = backend.record(request, "shop") { fail("unexpected approval") }
        assertEquals(2, result.entries.size)
        result.entries.forEach { it.assertOmitted(DomOmission.SENSITIVE) }
        val trace = backend.renderWithTrace(request)
        assertEquals(listOf(302, 200), trace.responses.map { it.status })
        assertEquals("https://shop.test/item?key=private", trace.responses.last().url)
        assertEquals("private body", trace.snapshot.html)
    }

    @Test
    fun marksDeniedResourcesWithoutSendingOrRetainingTheirUrl() = runTest {
        val hits = mutableListOf<String>()
        val backend = DomBackend(loads(DATA, "https://login:secret@denied.test/"), {
            hits += it.url
            response()
        }, allowUrl = { it == PAGE })
        val result = backend.record(BrowserRequest(PAGE), "shop") { true }
        assertEquals(listOf(PAGE), hits)
        assertEquals(3, result.entries.size)
        assertFalse(result.complete)
        result.entries.drop(1).forEach {
            it.assertOmitted(DomOmission.DENIED)
            assertNull(it.status)
        }
    }

    @Test
    fun appliesOneBodyBudgetWithoutSavingPrefixesOrChangingTheRender() = runTest {
        var requests = 0
        val backend = DomBackend(loads(DATA, DATA), {
            requests++
            response("雪")
        })
        val limited = backend.record(BrowserRequest(PAGE), "shop", maxBytes = 5) { true }
        assertTrue(limited.truncated)
        assertFalse(limited.complete)
        assertEquals(3, requests)
        assertContentEquals("雪".encodeToByteArray(), limited.entries.first().body)
        limited.entries.drop(1).forEach { it.assertOmitted(DomOmission.LIMIT) }
    }

    @Test
    fun refusesUnsupportedRequestsAndEncodings() = runTest {
        val post = DomBackend(loads(), { response() }) {
            method = Method.POST
            body = "private"
        }
        val entry = post.record(BrowserRequest(PAGE), "shop") { fail() }.entries.single()
        assertEquals(Method.POST, entry.method)
        entry.assertOmitted(DomOmission.UNSUPPORTED_REQUEST)
        val zipped = DomBackend(loads(), { response(headers = mapOf("Content-Encoding" to listOf("gzip"))) })
        zipped.record(BrowserRequest(PAGE), "shop") { fail() }.entries.single()
            .assertOmitted(DomOmission.UNSUPPORTED_ENCODING)
    }

    @Test
    fun rejectsInvalidConfigurationBeforeNetworkAndKeepsTheRequestLimit() = runTest {
        var requests = 0
        val backend = DomBackend(loads(*Array(150) { DATA }), { requests++; response() })
        val request = BrowserRequest(PAGE)
        assertFailsWith<IllegalArgumentException> { backend.record(request, "../shop") }
        assertFailsWith<IllegalArgumentException> { backend.record(request, "shop", maxBytes = -1) }
        assertFailsWith<IllegalArgumentException> { backend.record(request, "shop", maxBytes = 16_777_217) }
        assertEquals(0, requests)
        assertFailsWith<BrowserFailure> { backend.record(request, "shop") }
        assertEquals(144, requests)
    }

    @Test
    fun cancellationDoesNotFinishOrRetryARecording() = runTest {
        val entered = CompletableDeferred<Unit>()
        var requests = 0
        val backend = DomBackend(loads(DATA), {
            requests++
            if (it.url == PAGE) response() else {
                entered.complete(Unit)
                awaitCancellation()
            }
        })
        val recording = async { backend.record(BrowserRequest(PAGE), "shop") { true } }
        entered.await()
        recording.cancelAndJoin()
        assertTrue(recording.isCancelled)
        assertEquals(2, requests)
    }

}

class DomRecordingBoundaryTest {
    @Test
    fun dropsPersonalizedResponsesAndPropagatesApprovalErrorsOnce() = runTest {
        val request = BrowserRequest(PAGE)
        val identified = DomBackend(loads(), { response(it.userAgent) }) { userAgent = "private device id" }
        identified.record(request, "shop") { fail() }.entries.single().assertOmitted(DomOmission.SENSITIVE)

        val cause = IllegalStateException("stop")
        val backend = DomBackend(loads(DATA), { response() })
        var approvals = 0
        val failure = assertFailsWith<BrowserFailure> {
            backend.record(request, "shop") {
                approvals++
                throw cause
            }
        }
        assertEquals(cause.message, assertIs<IllegalStateException>(failure.cause).message)
        assertEquals(1, approvals)
    }

    @Test
    fun keepsTheBudgetForLaterApprovedResponses() = runTest {
        val backend = DomBackend(loads(DATA), { response() })
        val recording = backend.record(BrowserRequest(PAGE), "shop", maxBytes = 3) { it.url == DATA }
        recording.entries.first().assertOmitted(DomOmission.NOT_APPROVED)
        assertFalse(recording.truncated)
        assertEquals("abc", recording.entries.last().body?.decodeToString())
    }

    @Test
    fun omitsUncheckedIntegrityAndFetchHeadersOutsideTheFixtureFormat() = runTest {
        val backend = DomBackend({ url, html, _, services ->
            val resources = services as ResourceServices
            val script = ResourceRequest(Destination.SCRIPT, integrity = "sha256-AA==")
            assertNotNull(resources.loadResource(DATA, script))
            assertEquals("abc", resources.resource(DATA))
            RenderedDocument(html, url)
        }, { request ->
            if (request.url == PAGE) response() else response(headers = mapOf("X-Price" to listOf("499")))
        }).withResourcePolicy(ResourcePolicy.BROWSER)
        val recording = backend.record(BrowserRequest(PAGE), "shop") {
            assertEquals(PAGE, it.url)
            true
        }
        assertFalse(recording.complete)
        recording.entries[1].assertOmitted(DomOmission.UNSUPPORTED_REQUEST)
        recording.entries[2].assertOmitted(DomOmission.INCOMPLETE_RESPONSE)
    }

    @Test
    fun recordsTheDispatchedIdentityEvenIfTheTransportEditsItsRequest() = runTest {
        val backend = DomBackend(loads(), {
            it.url = DATA
            it.headers = emptyMap()
            response()
        })
        val auth = BrowserRequest(PAGE, headers = mapOf("Authorization" to "private"))
        backend.record(auth, "shop") { fail() }.entries.single().assertOmitted(DomOmission.SENSITIVE)
        assertEquals(PAGE, backend.record(BrowserRequest(PAGE), "shop") { true }.entries.single().url)
    }

    @Test
    fun skipsPartialAndUnrepresentableTextAndRejectsInjectedHeaders() = runTest {
        suspend fun checkOmission(expected: DomOmission, result: SkrapeResponse) {
            val backend = DomBackend(loads(), { result })
            backend.record(BrowserRequest(PAGE), "shop") { fail() }.entries.single().assertOmitted(expected)
        }
        checkOmission(DomOmission.INCOMPLETE_RESPONSE, response(status = 206))
        val partial = response(headers = mapOf("Content-Range" to listOf("bytes 0-2/9")))
        checkOmission(DomOmission.INCOMPLETE_RESPONSE, partial)
        checkOmission(DomOmission.UNSUPPORTED_ENCODING, response(headers = mapOf(
            "Content-Type" to listOf("text/html; charset=windows-1252"),
        )))
        checkOmission(DomOmission.SENSITIVE, response(headers = mapOf(
            "Content-Language" to listOf("en\r\nAuthorization: private"),
        )))
    }

    @Test
    fun boundsMetadataAndDeniedResourcesWithoutRetainingPrefixes() = runTest {
        val backend = DomBackend(loads(*Array(150) { DATA }), {
            response(headers = mapOf("Content-Language" to List(65) { "en" }))
        }, allowUrl = { it == PAGE })
        val recording = backend.record(BrowserRequest(PAGE), "shop") { fail() }
        assertTrue(recording.truncated)
        assertEquals(144, recording.entries.size)
        recording.entries.first().assertOmitted(DomOmission.LIMIT)
        recording.entries.drop(1).forEach { it.assertOmitted(DomOmission.DENIED) }
    }

    @Test
    fun neverOffersOpaqueOrCorsDeniedResourcesForApproval() = runTest {
        val other = "https://cdn.test/data"
        val backend = DomBackend({ url, html, _, services ->
            val resources = services as ResourceServices
            assertNull(resources.loadResource(other))
            val script = ResourceRequest(Destination.SCRIPT, mode = RequestMode.NO_CORS)
            assertTrue(checkNotNull(resources.loadResource(other, script)).opaque)
            RenderedDocument(html, url)
        }, {
            val type = if (it.url == other) "text/javascript" else "text/html"
            SkrapeResponse("private", SkrapeResponse.Status(200, "OK"), type, emptyMap(), cookies = emptyList())
        }).withResourcePolicy(ResourcePolicy.BROWSER)
        val recording = backend.record(BrowserRequest(PAGE), "shop") {
            assertEquals(PAGE, it.url)
            true
        }
        assertEquals(ResourcePolicy.BROWSER, recording.policy)
        assertEquals(3, recording.entries.size)
        recording.entries.drop(1).forEach { it.assertOmitted(DomOmission.DENIED) }
    }
}

private fun DomRecordedHop.assertOmitted(reason: DomOmission) {
    assertEquals(reason, omission)
    assertNull(url)
    assertNull(body)
    assertNull(contentType)
    assertNull(sha256)
    assertTrue(headers.isEmpty())
    assertFalse(exactBytes)
}
