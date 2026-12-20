package it.skrape.browser.dom

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.protocol.Credentials
import it.skrape.browser.protocol.Destination
import it.skrape.browser.protocol.PolicyFlag
import it.skrape.browser.protocol.RequestMode
import it.skrape.browser.protocol.ResourceRequest
import it.skrape.browser.protocol.WorkerWire
import it.skrape.fetcher.SkrapeResponse
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class ResourcePolicyTest {
    private val page = "https://shop.example.org/"
    private val api = "https://api.example.org/data"
    private val origin = page.dropLast(1)
    private val read = ResourceRequest(Destination.FETCH)
    private val embed = ResourceRequest(Destination.SCRIPT, RequestMode.NO_CORS)
    private val module = ResourceRequest(Destination.MODULE)
    private val cors = "Access-Control-Allow-Origin"

    private fun response(
        vararg headers: Pair<String, String>,
        status: Int = 200,
        type: String = "text/javascript",
    ) = SkrapeResponse(
        "data", SkrapeResponse.Status(status, "test"), type,
        headers.groupBy({ it.first }, { it.second }), cookies = emptyList(),
    )

    @Test
    fun onlyExplicitUnambiguousGrantsMakeCrossOriginGetResponsesReadable() {
        val owner = address(page)
        fun check(request: ResourceRequest, response: SkrapeResponse): Boolean {
            val load = ResourceLoad(owner, request, ContentPolicy(owner, emptyList()))
            return load.permits(address(api)) && load.accepts(response) && load.usable(response)
        }
        assertFalse(check(embed, response(status = 0)))
        assertFalse(check(read, response(cors to "*", status = 0)))
        assertTrue(check(embed, response()))
        assertFalse(check(embed, response("Cross-Origin-Resource-Policy" to "same-origin")))
        for (request in listOf(module, read, embed.copy(mode = RequestMode.CORS))) {
            assertFalse(check(request, response()))
            assertFalse(check(request, response(cors to origin, cors.lowercase() to origin)))
            assertFalse(check(request, response(cors to page)))
            assertTrue(check(request, response(cors.lowercase() to origin)))
            assertTrue(check(request, response(cors to "*")))
        }
        val include = read.copy(credentials = Credentials.INCLUDE)
        assertFalse(check(include, response(cors to "*", "Access-Control-Allow-Credentials" to "true")))
        assertFalse(check(include, response(cors to origin)))
        assertTrue(check(include, response(cors to origin, "Access-Control-Allow-Credentials" to "true")))
        assertFalse(check(read.copy(mode = RequestMode.SAME_ORIGIN), response(cors to "*")))
    }

    @Test
    fun enforcesEveryRedirectAndDropsCredentialsAndCrossOriginCookies() = runTest {
        val last = "https://third.example.org/file"
        val seen = mutableListOf<String>()
        val browser = DomBackend(
            renderer = { url, html, _, services ->
                assertNull(services.resource(api))
                assertEquals("data", services.resource(api))
                assertEquals("data", services.resource(api))
                RenderedDocument(html, url)
            },
            fetch = { request ->
                seen += request.url
                when (request.url) {
                    page -> response("Set-Cookie" to "id=private", type = "text/html")
                    api -> {
                        assertEquals(mapOf("Origin" to origin), request.headers)
                        assertTrue(request.cookies.isEmpty())
                        val grant = if (seen.size == 2) "https://elsewhere.test" else origin
                        response(cors to grant, "Location" to last, "Set-Cookie" to "id=other", status = 302)
                    }
                    else -> {
                        assertEquals(last, request.url)
                        assertEquals(mapOf("Origin" to "null"), request.headers)
                        response(cors to "null")
                    }
                }
            },
            allowExternalResource = { true },
        ) { headers = mapOf("Authorization" to "private") }.withResourcePolicy(ResourcePolicy.BROWSER)
        browser.render(BrowserRequest(page))
        assertEquals(listOf(page, api, api, last, api, last), seen)
    }

    @Test
    fun upgradesBeforeCheckingPortsAndMatchesDecodedPathSegments() {
        val owner = address("http://shop.example.org/")
        val policy = ContentPolicy(owner, listOf(
            "upgrade-insecure-requests; connect-src 'self' https://api.example.org/data/v1/",
        ))
        val secure = policy.upgrade(owner)
        assertTrue(secure.sameOrigin(address(page)))
        assertTrue(policy.allows(read, secure, false))
        assertTrue(policy.allows(read, address(api + "/%761/item"), false))
        assertFalse(policy.allows(read, address(api + "%2Fv1/item"), false))
        assertFalse(policy.allows(read, address(api + "/v1"), false))
        assertTrue(policy.allows(read, address(api + "/v1"), true))
        assertEquals(8080, policy.upgrade(address("http://shop.example.org:8080/")).port)
    }

    @Test
    fun serializesAllApplicablePolicyChecksAndCountsUtf8Bytes() {
        val policy = ContentPolicy(address(page), listOf("default-src 'none'; form-action 'self'; base-uri 'self'"))
        assertEquals(setOf(
            PolicyFlag.SCRIPT_ELEMENT, PolicyFlag.STYLE_ELEMENT, PolicyFlag.BLOCK_STYLE_ATTRIBUTES,
            PolicyFlag.BLOCK_EVAL, PolicyFlag.BLOCK_WASM, PolicyFlag.FORM_ACTION, PolicyFlag.BASE_URI,
        ), policy.flags().toSet())
        val large = ContentPolicy(address(page), emptyList())
        large.add("é".repeat(WorkerWire.POLICY_BYTES / 2), meta = true)
        assertFailsWith<BrowserFailure> { large.add("x", meta = true) }
    }

    @Test
    fun multiplePoliciesIntersectIncludingFallbacksPortsAndNonceSources() {
        val policy = ContentPolicy(address(page), listOf(
            "default-src 'none'; script-src https://*.example.org:8443/assets/ 'nonce-aa'; connect-src 'self'",
            "script-src https://cdn.example.org:8443 'nonce-aa'; script-src *",
        ))
        assertTrue(policy.allows(embed, address("https://cdn.example.org:8443/assets/app.js"), false))
        assertFalse(policy.allows(embed, address("https://cdn.example.org:8443/other/app.js"), false))
        assertFalse(policy.allows(embed, address("https://cdn.example.org/assets/app.js"), false))
        assertFalse(policy.allows(embed, address("https://other.example.org:8443/assets/a"), false))
        assertFalse(policy.allows(read, address(api), false))
        assertTrue(policy.allows(read, address(page), false))
        assertTrue(policy.allowsInline("script-src-elem", "aa") { false })
        policy.add("script-src 'none'", meta = true)
        assertFalse(policy.allowsInline("script-src-elem", "aa") { false })
        assertFalse(policy.allows(embed.copy(nonce = "aa"), address(page), false))
    }
}
