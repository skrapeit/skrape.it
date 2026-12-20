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
        type: String? = "text/javascript",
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
        assertFalse(check(embed.copy(integrity = "sha256-abc"), response()))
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
    fun scriptAndStyleMimeChecksFollowDestinationOriginAndNoSniff() {
        val owner = address(page)
        val policy = ContentPolicy(owner, emptyList())
        val plain = response(type = "text/plain")
        val strict = response("X-Content-Type-Options" to "nosniff", type = "text/plain")
        for (request in listOf(embed, embed.copy(destination = Destination.STYLE))) {
            val resource = ResourceLoad(owner, request, policy)
            assertTrue(resource.usable(plain))
            assertFalse(resource.usable(strict))
            assertTrue(resource.permits(address(api)))
            assertFalse(resource.usable(plain))
            assertFalse(resource.usable(response(status = 404)))
        }
        assertFalse(ResourceLoad(owner, module, policy).usable(plain))
        assertFalse(ResourceLoad(owner, module, policy).usable(response(type = null)))
        assertTrue(ResourceLoad(owner, read, policy).usable(response(status = 404)))
    }

    @Test
    fun sandboxAllowsOnlyExplicitCapabilitiesAndCannotBeRelaxedByMeta() {
        val owner = address(page)
        assertFailsWith<BrowserFailure> { ContentPolicy(owner, listOf("sandbox allow-scripts")) }
        val restricted = ContentPolicy(owner, listOf("sandbox allow-same-origin"))
        restricted.add("sandbox allow-scripts allow-forms", meta = true)
        assertFalse(restricted.allowsInline("script-src-elem", "") { true })
        assertFalse(restricted.allowsUrl("form-action", page))
        val enabled = ContentPolicy(owner, listOf("sandbox allow-same-origin allow-scripts allow-forms"))
        assertTrue(enabled.allowsInline("script-src-elem", "") { false })
        assertTrue(enabled.allowsUrl("form-action", page))
        assertFalse(enabled.allowsUrl("form-action", "data:text/html,test"))
    }

    @Test
    fun wildcardResponseHeadersDependOnCredentialsAndNeverExposeCookies() {
        val response = response(
            "Access-Control-Expose-Headers" to "*",
            "X-Next-Page" to "2", "Content-Language" to "de", "Set-Cookie" to "session=value",
        )
        val result = DocumentResponse(address(api), response, null, redirected = false, cors = true)
        val visible = result.visibleHeaders(Credentials.OMIT)
        assertEquals("2", visible["x-next-page"])
        assertFalse("set-cookie" in visible)
        assertEquals(mapOf("content-language" to "de"), result.visibleHeaders(Credentials.INCLUDE))
    }

    @Test
    fun exposesOnlyValidNamedHeadersAndIgnoresMalformedGrants() {
        fun visible(grant: String): Map<String, String> {
            val response = response(
                "Access-Control-Expose-Headers" to grant, "Content-Type" to "text/plain",
                "X-Id" to "a\tb", "X-Id" to "c", "X-Private" to "hidden", "X-Bad" to "a\nb",
                "Bad Name" to "invalid", "Set-Cookie2" to "secret", "X-Invalid" to "a\u007Fb",
            )
            return DocumentResponse(address(api), response, null, redirected = false, cors = true)
                .visibleHeaders(Credentials.OMIT)
        }
        val safe = mapOf("content-type" to "text/plain")
        assertEquals(safe + ("x-id" to "a b, c"), visible("x-ID, , X-Bad, X-Invalid, Set-Cookie2"))
        assertEquals(safe, visible("*, bad name"))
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
    fun countsAddressBytesBeforeCallingTheTransport() {
        val remaining = WorkerWire.URL_BYTES - page.length
        val limit = page + "é".repeat(remaining / 2) + "x".repeat(remaining % 2)
        assertEquals(WorkerWire.URL_BYTES, limit.encodeToByteArray().size)
        assertNull(resourceAddress(limit + "x"))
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
        val custom = address("http://shop.example.org:8080/")
        val upgraded = policy.upgrade(custom)
        assertEquals("https://shop.example.org:8080", upgraded.serializedOrigin)
        assertFalse(policy.allows(read, upgraded, false))
        val samePort = ContentPolicy(custom, listOf("connect-src 'self'"))
        assertTrue(samePort.allows(read, upgraded, false))
        assertFalse(samePort.allows(read, secure, false))
    }

    @Test
    fun matchesSchemesPortsAndExactPathsIndependently() {
        fun allows(source: String, url: String) =
            ContentPolicy(address(page), listOf("connect-src $source")).allows(read, address(url), false)

        assertTrue(allows("*", api))
        assertTrue(allows("https:", api))
        assertFalse(allows("https:", "http://api.example.org/data"))
        assertTrue(allows("http://*:80/data", api))
        assertFalse(allows("http://*:80/data", "https://api.example.org:8080/data"))
        assertFalse(allows("http://*:80/data", "http://api.example.org:8080/data"))
        assertFalse(allows("http://*:80/data", "$api/more"))
        assertTrue(allows("api.example.org:*/data", "https://api.example.org:8443/data?q=1"))
        assertFalse(allows("api.example.org:*/data", "https://api.example.org:8443/other"))
    }

    @Test
    fun integrityRequiresEveryRecognizedDigestAndAttributeHashesNeedOptIn() {
        val policy = ContentPolicy(address(page), listOf(
            "script-src 'sha256-a' 'sha384-b'; style-src 'unsafe-hashes' 'sha512-c'",
        ))
        fun allows(integrity: String) = policy.allows(module.copy(integrity = integrity), address(api), false)

        assertTrue(allows("sha256-a sha384-b"))
        assertFalse(allows("sha256-a sha384-other"))
        assertFalse(allows("unknown-a"))
        assertFalse(policy.allowsInline("script-src-attr", "") { true })
        assertTrue(policy.allowsInline("style-src-attr", "") { it == "'sha512-c'" })
        assertTrue(PolicyFlag.HASHED_STYLE_ATTRIBUTE in policy.flags())
    }

    @Test
    fun strictDynamicSuppressesInlineScriptsIndependentlyOfEvalAndStyles() {
        val policy = ContentPolicy(address(page), listOf(
            "script-src 'unsafe-inline' 'strict-dynamic' 'unsafe-eval'; style-src 'unsafe-inline'",
        ))
        assertFalse(policy.allowsInline("script-src-elem", "") { false })
        assertTrue(policy.allowsInline("style-src-attr", "") { false })
        assertEquals(setOf(PolicyFlag.SCRIPT_ELEMENT, PolicyFlag.STYLE_ELEMENT), policy.flags().toSet())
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
        assertFailsWith<BrowserFailure> { ContentPolicy(address(page), List(33) { "default-src *" }) }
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
