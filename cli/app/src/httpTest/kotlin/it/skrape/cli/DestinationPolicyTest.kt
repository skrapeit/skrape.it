package it.skrape.cli

import kotlin.test.*

class DestinationPolicyTest {
    @Test
    fun rejectsPrivateAndSpecialAddressesBeforeConnecting() {
        for (ip in listOf(
            "0.0.0.0", "127.1.1.1", "10.0.0.1", "100.64.0.1", "100.127.255.255", "169.254.169.254",
            "172.16.0.1", "172.31.255.255", "192.168.1.1", "192.0.2.1", "198.18.0.1", "198.19.0.1",
            "198.51.100.1", "203.0.113.1", "224.1.1.1", "255.255.255.255", "::1", "::ffff:127.0.0.1",
        )) assertFalse(publicAddress(ip), ip)
        for (ip in listOf("1.1.1.1", "172.15.0.1", "172.32.0.1", "100.128.0.1")) assertTrue(publicAddress(ip), ip)
        for (host in listOf("127.1", "a.local", "a.internal", "localhost", "localhost.", "127.0.0.1", "x.onion")) {
            assertFalse(publicName(host), host)
        }
        assertTrue(publicName("shop.skrape.it"))
    }

    @Test
    fun keepsRedirectsOnTheGrantedOriginAndDropsSecrets() {
        val page = assertNotNull(destination("https://store.example/cart/start?key=hidden#fragment"))
        assertEquals("https://store.example/cart/start", page.redacted())
        assertEquals("https://store.example/cart/done", page.redirect("done")?.redacted())
        assertEquals("https://store.example/done", page.redirect("/done")?.redacted())
        for (target in listOf(
            "http://store.example/", "//other.example/", "https://store.example:8443", "https://user@store.example",
            "file:///test", "//store.example\\@other.example", "/public/../private", "/%2e%2e/private",
        )) assertNull(page.redirect(target), target)
    }

    @Test
    fun appliesMatchingAccessRulesBeforeEveryHop() {
        val policy = Robots("""
            User-agent: Example
            Disallow: /

            User-agent: other
            User-agent: skrapeit
            Disallow: /cart* # never load

            User-agent: *
            Disallow: /skip$
        """.trimIndent())
        assertFalse(policy.allows("/cart/product"))
        assertFalse(policy.allows("/skip"))
        assertTrue(policy.allows("/skipper"))
        assertFalse(Robots("User-agent: *\nCrawl-delay: 5").allows("/"))
    }
}
