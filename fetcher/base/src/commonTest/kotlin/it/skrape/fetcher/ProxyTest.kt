package it.skrape.fetcher

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class ProxyTest {
    @Test
    fun allFormsReplaceTheCompleteRouteAndCopiesKeepTheirOwnSelection() {
        val request = Request()
        assertNull(request.proxy)
        val shared = proxyConfig {
            host = "residential.byteful.com"
            port = 8765
            username = "private_c_de_s_123"
            password = "secret:@%"
            connectHeaders { "X-Route" to "first" }
            connectHeaders { "x-route" to "canary" }
        }
        request.proxyConfig = shared
        val copy = request.copy()
        request.proxy = "HTTP://localhost:3128/"
        assertEquals("http://localhost:3128", request.proxy)
        assertNull(request.proxyConfig?.username)
        assertEquals(emptyMap(), request.proxyConfig?.connectHeaders)
        request.proxy {
            host = "p2.mangoproxy.com"
            port = 2334
        }
        assertEquals("http://p2.mangoproxy.com:2334", request.proxy)
        request.proxy = null
        assertNull(request.proxyConfig)
        assertEquals(shared, copy.proxyConfig)
        assertEquals("private_c_de_s_123", shared.username)
        assertEquals("secret:@%", shared.password)
        assertEquals(mapOf("x-route" to "canary"), shared.connectHeaders)
        for (secret in listOf("private", "secret", "canary")) {
            assertFalse(secret in copy.toString())
            assertFalse(secret in shared.toString())
        }
    }

    @Test
    fun routeIdentityIncludesCredentialsAndHeaders() {
        fun gateway(secret: String, route: String) = proxyConfig {
            host = "example.test"
            port = 8080
            username = "user"
            password = secret
            connectHeaders {
                "X-Zone" to route
                "X-Tenant" to "app"
            }
        }
        val config = gateway("a", "east")
        val snapshot = config.connectHeaders
        if (snapshot is MutableMap<*, *>) snapshot.clear()
        assertEquals(gateway("a", "east"), config)
        assertNotEquals(gateway("a", "west"), config)
        assertNotEquals(gateway("b", "east"), config)
    }

    @Test
    fun ipv6AddressesRoundTripWithoutDoubleBrackets() {
        val request = Request().apply { proxy = "socks5://[::1]:1080" }
        assertEquals("::1", request.proxyConfig?.host)
        assertEquals(ProxyProtocol.SOCKS5, request.proxyConfig?.protocol)
        assertEquals("socks5://[::1]:1080", request.proxy)
        request.proxy { host = "2001:db8::1"; port = 65535 }
        assertEquals("http://[2001:db8::1]:65535", request.proxy)
    }

    @Test
    fun rejectsMalformedOrAmbiguousEndpointsWithoutEchoingTheInput() {
        val request = Request().apply { proxy = "http://localhost:3128" }
        for (endpoint in listOf(
            "", "localhost:8080", "http://secret:password@localhost:80", "https://proxy:3128", "ftp://proxy:80",
            "http://localhost", "http://:80", "http://localhost:0", "http://p:65536", "http://a:80/path",
            "http://a:80?secret", "http://a:80#secret", "http://::1:8080", "http://[1::2::3]:80",
            "http://[::1:80", "http://::1]:80", "http://[host]:80", "http://host:80:81",
            "http://[1:2:3]:80", "http://a..b:80", "http://localhost:80,direct://",
        )) {
            val error = assertFailsWith<IllegalArgumentException> { request.proxy = endpoint }
            assertFalse("secret" in error.message.orEmpty())
        }
        assertEquals("http://localhost:3128", request.proxy)
    }

    @Test
    fun validatesCredentialsAndConnectFieldsBeforeUse() {
        fun rejects(block: ProxyBuilder.() -> Unit) {
            val failure = assertFailsWith<IllegalArgumentException> {
                proxyConfig {
                    host = "gateway.example"
                    port = 8000
                    block()
                }
            }
            assertFalse("secret" in failure.message.orEmpty())
        }
        rejects { username = "secret" }
        rejects { password = "secret" }
        rejects { username = "user:secret"; password = "key" }
        rejects { username = " "; password = "secret" }
        rejects { username = "line\nbreak"; password = "secret" }
        rejects { host = "bad host" }
        rejects { host = "[localhost]" }
        rejects { host = "a".repeat(254) }
        rejects { host = "secret@proxy" }
        rejects { password = "secret\r\n"; username = "example" }
        rejects { protocol = ProxyProtocol.SOCKS5; connectHeaders { "X-Id" to "secret" } }
        rejects { connectHeaders { "X-Id" to "secret\r\nX-Other: value" } }
        for (key in listOf("", "bad name", "HOST", "Proxy-Authorization", "content-length", "Connection", "Cookie")) {
            rejects { connectHeaders { key to "secret" } }
        }
    }
}
