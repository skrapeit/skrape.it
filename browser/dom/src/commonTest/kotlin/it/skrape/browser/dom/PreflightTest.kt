package it.skrape.browser.dom

import it.skrape.browser.protocol.*
import it.skrape.fetcher.Method
import it.skrape.fetcher.Request
import it.skrape.fetcher.SkrapeResponse
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class PreflightTest {
    private val page = "https://shop.example.org/"
    private val origin = page.dropLast(1)
    private val api = "https://api.example.net/item"
    private val other = "https://cdn.example.net/other"
    private val read = ResourceRequest(Destination.FETCH)
    private val extended = ResourcePolicy.BROWSER_WITH_REQUESTS

    private fun grant(
        status: Int = 200,
        from: String = origin,
        headers: String = "authorization, x-app, content-type",
        methods: String = "PUT",
        extra: Map<String, String> = emptyMap(),
    ) = SkrapeResponse(
        "text", SkrapeResponse.Status(status, "test"), "text/plain",
        (mapOf(
            "Access-Control-Allow-Origin" to from,
            "Access-Control-Allow-Credentials" to "true",
            "Access-Control-Allow-Headers" to headers,
            "Access-Control-Allow-Methods" to methods,
        ) + extra).mapValues { listOf(it.value) },
        cookies = emptyList(),
    )

    private fun services(policy: ResourcePolicy = extended, fetch: (Request) -> SkrapeResponse): ResourceServices =
        NavigationSession(
            Request(url = page, headers = mapOf("Authorization" to "private"), cookies = mapOf("id" to "private")),
            fetch = { fetch(it) },
            policy = policy,
            allowUrl = { true },
        ).services(address(page))

    @Test
    fun defaultsCannotEscalateToWritesOrForwardCustomHeaders() = runTest {
        val options = FetchOptions("PATCH", mapOf("x-app" to "demo"), "hello")
        for (policy in listOf(ResourcePolicy.SAME_ORIGIN, ResourcePolicy.BROWSER)) {
            val service = services(policy) { fail("unexpected transport") }
            assertNull(service.loadResource(page, read.copy(fetch = options)))
            assertNull(service.loadResource(api, read.copy(fetch = options)))
        }
        val headers = FetchOptions(headers = mapOf("x-app" to "demo"))
        assertNull(services(ResourcePolicy.BROWSER) { fail() }.loadResource(api, read.copy(fetch = headers)))
        val legacy = services(ResourcePolicy.SAME_ORIGIN) {
            assertFalse("x-app" in it.headers)
            grant()
        }
        assertNotNull(legacy.loadResource(page, read.copy(fetch = headers)))
    }

    @Test
    fun deniesRedirectedOrAmbiguousGrantsAndRequiresExplicitAuthorization() = runTest {
        val auth = read.copy(fetch = FetchOptions("PUT", mapOf("authorization" to "Bearer example"), "body"))
        for (denied in listOf(
            grant(301, extra = mapOf("Location" to other)), grant(403), grant(from = "null"),
            grant(headers = "*"), grant(headers = "authorization, bad header"), grant(methods = "put"),
            grant(extra = mapOf("access-control-allow-origin" to origin)),
        )) {
            val methods = mutableListOf<Method>()
            val service = services { methods.add(it.method); denied }
            assertNull(service.loadResource(api, auth))
            assertEquals(listOf(Method.OPTIONS), methods)
        }
    }

    @Test
    fun stripsForbiddenHeadersAndUsesSafelistsAndAnOriginScopedCache() = runTest {
        val methods = mutableListOf<Method>()
        val service = services {
            methods.add(it.method)
            assertFalse("cookie" in it.headers || "host" in it.headers || "sec-fetch-site" in it.headers)
            assertEquals(origin, it.headers["Origin"])
            assertTrue(it.cookies.isEmpty())
            grant(headers = "*", methods = "*")
        }
        val headers = mapOf("cookie" to "private", "host" to "wrong", "sec-fetch-site" to "same-origin")
        val simple = read.copy(fetch = FetchOptions(headers = headers + ("range" to "bytes=0-8")))
        assertNotNull(service.loadResource(api, simple))
        val unsafe = read.copy(fetch = FetchOptions(headers = mapOf("accept" to "a".repeat(129))))
        assertNotNull(service.loadResource(api, unsafe))
        assertNotNull(service.loadResource(api, unsafe))
        assertNotNull(service.loadResource(other, unsafe))
        assertNull(service.loadResource(api, unsafe.copy(credentials = Credentials.INCLUDE)))
        assertEquals(
            listOf(Method.GET, Method.OPTIONS, Method.GET, Method.GET, Method.OPTIONS, Method.GET, Method.OPTIONS),
            methods,
        )
    }

    @Test
    fun formPostsAvoidPreflightWhileJsonNeedsAnExplicitContentTypeGrant() = runTest {
        val requests = mutableListOf<Request>()
        val service = services {
            requests.add(it)
            grant(headers = "content-type")
        }
        suspend fun post(type: String) {
            val options = FetchOptions("POST", mapOf("content-type" to type, "accept-language" to "de"), "q=test")
            assertNotNull(service.loadResource(api, read.copy(fetch = options)))
        }

        post("application/x-www-form-urlencoded;charset=UTF-8")
        post("application/json")
        assertEquals(listOf(Method.POST, Method.OPTIONS, Method.POST), requests.map { it.method })
        assertEquals("content-type", requests[1].headers["Access-Control-Request-Headers"])
        assertEquals("q=test", requests.last().body)
    }

    @Test
    fun opaqueReadsDropHeadersAndExposeNeitherMetadataNorCookies() = runTest {
        val service = services {
            assertEquals(mapOf("accept" to "text/plain"), it.headers)
            grant(extra = mapOf("X-Total" to "12", "Access-Control-Expose-Headers" to "*"))
        }
        val headers = mapOf("x-app" to "app", "range" to "bytes=0-8", "accept" to "text/plain")
        val request = read.copy(mode = RequestMode.NO_CORS, fetch = FetchOptions(headers = headers))
        val response = assertNotNull(service.loadResource(api, request))
        assertTrue(response.opaque)
        assertTrue(response.visibleHeaders(request.credentials).isEmpty())
        assertNull(service.loadResource(api, request.copy(fetch = FetchOptions("DELETE"))))
    }

    @Test
    fun credentialedCookiesAreHostScopedAndNeverTravelOnPreflight() = runTest {
        val requests = mutableListOf<Request>()
        val service = services {
            requests.add(it)
            val cookie = when {
                it.method == Method.OPTIONS -> "wrong=preflight; SameSite=None; Secure"
                requests.size == 2 -> "id=target; HttpOnly; SameSite=None; Secure"
                else -> "wrong=lax; SameSite=Lax; Secure"
            }
            grant(extra = mapOf("Set-Cookie" to cookie, "Access-Control-Max-Age" to "0"))
        }
        val put = read.copy(credentials = Credentials.INCLUDE, fetch = FetchOptions("PUT", body = "data"))
        repeat(3) { assertNotNull(service.loadResource(api, put)) }
        assertNotNull(service.loadResource(api, read))
        assertNotNull(service.loadResource(other, read.copy(credentials = Credentials.INCLUDE)))
        assertEquals(listOf(null, null, null, "id=target", null, "id=target", null, null),
            requests.map { it.headers["Cookie"] })
        for (request in requests) {
            assertTrue(request.cookies.isEmpty())
            assertNull(request.authentication)
            assertFalse("Authorization" in request.headers)
            assertFalse(request.followRedirects)
            if (request.method == Method.OPTIONS) assertNull(request.body)
        }
    }

    @Test
    fun crossOriginRedirectsDropPostMetadataOrStopBeforeForwardingABody() = runTest {
        val requests = mutableListOf<Request>()
        val post = read.copy(fetch = FetchOptions("POST", mapOf("content-type" to "text/plain"), "payload"))
        for (status in listOf(303, 307)) {
            val browser = services {
                requests.add(it)
                if (it.url == page) grant(status, extra = mapOf("Location" to api)) else grant()
            }
            val result = browser.loadResource(page, post)
            if (status == 303) {
                assertNotNull(result)
                val redirected = requests.last()
                assertEquals(Method.GET, redirected.method)
                assertNull(redirected.body)
                assertEquals(mapOf("Origin" to origin), redirected.headers)
            } else {
                assertNull(result)
            }
        }
        assertEquals(listOf(page, api, page), requests.map { it.url })
    }

    @Test
    fun redirectsStripAuthorizationAndRecheckCorsAtTheNextOrigin() = runTest {
        val requests = mutableListOf<Request>()
        val service = services {
            requests.add(it)
            when {
                it.method == Method.OPTIONS -> grant()
                it.url == api -> grant(302, extra = mapOf("Location" to other))
                else -> grant(from = "null")
            }
        }
        val auth = read.copy(fetch = FetchOptions(headers = mapOf("authorization" to "Bearer example")))
        assertNotNull(service.loadResource(api, auth))
        assertEquals(listOf(Method.OPTIONS, Method.GET, Method.GET), requests.map { it.method })
        assertEquals("Bearer example", requests[1].headers["authorization"])
        assertEquals(mapOf("Origin" to "null"), requests.last().headers)
    }
}
