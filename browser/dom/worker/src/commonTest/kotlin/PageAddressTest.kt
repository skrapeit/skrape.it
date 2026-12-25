package it.skrape.script.host

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class PageAddressTest {
    @Test
    fun splitsScriptAddressesWithoutConfusingFragmentsAndIpv6Ports() {
        val base = "https://[::1]:00443/a/"
        fun parse(input: String) = urlParts(base, input)?.lines()

        assertEquals(listOf("https:", "//", "[::1]", "", "/a/b", "?q", "#c?d"), parse("b?q#c?d"))
        assertEquals(listOf("http:", "//", "shop.test", "8080", "/", "", ""), parse("HTTP://Shop.Test:8080"))
        assertEquals(listOf("data:", "", "", "", "text/plain,ab", "", ""), parse("data:text/plain,a\nb"))
        assertNull(urlParts(base, "http://host:65536"))
        assertNull(urlParts(base, "https://host:1:2"))
        assertNull(urlParts(base, "http://:80/"))
    }

    @Test
    fun resolvesPathsAndSuffixesOnEveryPlatform() {
        val base = "https://example.test/a/page?x=1#old"
        assertEquals("https://example.test/next", resolveUrl("https://example.test#old", "next"))
        assertEquals("https://example.test/a/page?x=1", resolveUrl(base, ""))
        assertEquals("https://example.test/a/page?x=1#new", resolveUrl(base, "#new"))
        assertEquals("https://example.test/a/page?k=1&k=2", resolveUrl(base, "?k=1&k=2"))
        assertEquals("https://example.test/a%20b/file", resolveUrl(base, "../a b/./file"))
        assertEquals("https://cdn.test/script", resolveUrl(base, "//cdn.test/script"))
    }

    @Test
    fun resolvesPaddedLinksAgainstThePageBase() {
        val base = resolveUrl("https://a.test/", " https://cdn.test/p/ ")
        assertEquals("https://other.test/x", resolveUrl(base, " https://other.test/x "))
        assertEquals("https://cdn.test/p/x%20y?q=a%20b#part", resolveUrl(base, " x%20y?q=a%20b#part "))
        assertEquals("https://cdn.test/p/", resolveUrl(base, "   "))
    }

    @Test
    fun rejectsInvalidDocumentAddresses() {
        for (invalid in listOf("file:///data", "https://a@b", "https://#x", "https://a\\b", "https://:80")) {
            assertFailsWith<IllegalArgumentException> { validatedAddress(invalid) }
        }
    }
}
