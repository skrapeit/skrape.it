package it.skrape.script.host

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class PageAddressTest {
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
    fun rejectsInvalidDocumentAddresses() {
        for (invalid in listOf("file:///data", "https://a@b", "https://#x", "https://a\\b", "https://:80")) {
            assertFailsWith<IllegalArgumentException> { validatedAddress(invalid) }
        }
    }
}
