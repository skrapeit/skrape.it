package it.skrape.browser.dom

import it.skrape.fetcher.SkrapeResponse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

internal class WorkerChecksTest {
    private val url = address("https://example.test/quote.js")
    private val resource = DocumentResponse(
        url, SkrapeResponse("quote", SkrapeResponse.Status(200, "OK"), null, emptyMap(), cookies = emptyList()),
        binaryBody = null, redirected = false,
    )

    @Test
    fun unavailableStrongestRequirementCannotFallBackToAWeakerMatch() {
        val checked = mutableListOf<String>()
        val checks = WorkerChecks { algorithm, _ ->
            checked += algorithm
            if (algorithm == "sha384") null else byteArrayOf(1)
        }
        assertFalse(checks.intact(resource, "sha256-AQ== sha384-AQ=="))
        assertEquals(listOf("sha384"), checked)
        assertTrue(checks.intact(resource, "sha256-AA== sha512-AQ=="))
        assertFalse(checks.intact(resource, "sha512-!"))
    }

    @Test
    fun alternativeTokensShareOneDigestPerResourceAndAcceptUnpaddedUrlAlphabet() {
        var calls = 0
        val checks = WorkerChecks { algorithm, bytes ->
            assertEquals("sha256", algorithm)
            assertEquals("quote", bytes.decodeToString())
            calls++
            byteArrayOf(-5, -1)
        }
        assertTrue(checks.intact(resource, "sha256-AAAA sha256--_8"))
        assertEquals(1, calls)
        val policy = ContentPolicy(url, listOf("script-src 'sha256-+/8='"))
        assertTrue(checks.allowsInline(policy, "script-src-elem", "\nquote"))
        assertEquals(2, calls)
    }
}
