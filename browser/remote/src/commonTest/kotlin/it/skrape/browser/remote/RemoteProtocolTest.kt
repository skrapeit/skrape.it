package it.skrape.browser.remote

import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.Navigation
import it.skrape.browser.UnsupportedBrowserOption
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Duration.Companion.milliseconds

class RemoteProtocolTest {
    @Test
    fun namedProfilesRequireMatchingPeersAndNeverSerializeTheGateway() {
        val request = BrowserRequest("https://example.test/").apply { proxyProfile = "residential-de" }
        val encoded = encodeRequest(request)
        assertContains(encoded, "\"version\":2")
        assertContains(encoded, """"proxyProfile":"residential-de"""")
        assertEquals(request, decodeRequest(encoded))
        assertFailsWith<IllegalArgumentException> { decodeRequest(encoded.replace("\"version\":2", "\"version\":1")) }
        assertFailsWith<IllegalArgumentException> { decodeRequest(encoded.replace("residential-de", "user:pass@host")) }
        assertFailsWith<IllegalArgumentException> { decodeRequest(encoded.dropLast(1) + ",\"proxy\":{}}") }
        val snapshot = BrowserSnapshot("html", request.url)
        assertFailsWith<IllegalArgumentException> { decodeSnapshot(encodeSnapshot(snapshot), request.wireVersion) }
        assertFailsWith<IllegalArgumentException> { decodeSnapshot(encodeSnapshot(snapshot, request.wireVersion)) }
        val raw = BrowserRequest(request.url).apply { proxy = "http://127.0.0.1:8080" }
        assertFailsWith<UnsupportedBrowserOption> { encodeRequest(raw) }
        assertFailsWith<IllegalArgumentException> { encodeRequest(raw.copy(proxyProfile = "name")) }
        assertFailsWith<UnsupportedBrowserOption> { encodeRequest(request.copy(headers = mapOf("X-Site" to "key"))) }
    }

    @Test
    fun unknownStepsAndKeysReportOnlyTheRejectedIndex() {
        for (operation in listOf("""{"type":"private"}""", """{"type":"press","key":"private"}""")) {
            val payload = """
                {"version":1,"url":"https://example.test/","timeoutMillis":5000,
                 "steps":[{"type":"click","selector":"#submit"},$operation]}
            """.trimIndent()
            val error = assertFailsWith<UnknownRemoteAction> { decodeRequest(payload) }
            assertEquals(1, error.stepIndex)
            assertEquals("Unsupported browser action at step 2", error.message)
        }
    }

    @Test
    fun navigationCanOmitCookieMetadataButEveryHeaderNeedsAValue() {
        val navigation = Navigation(200, headers = listOf("Set-Cookie" to "id=1"))
        val page = BrowserSnapshot("html", "https://example.test/", navigation)
        val encoded = encodeSnapshot(page)
        assertEquals(page, decodeSnapshot(encoded))
        val malformed = encoded.replace("""["Set-Cookie","id=1"]""", """["Set-Cookie"]""")
        assertFailsWith<IllegalArgumentException> { decodeSnapshot(malformed) }
    }

    @Test
    fun keepsTheVersionOneMillisecondWireFormat() {
        val request = BrowserRequest("https://example.test/", timeout = 1_234.milliseconds)
        val encoded = encodeRequest(request)
        assertContains(encoded, "\"timeoutMillis\":1234")
        assertEquals(request, decodeRequest(encoded))
        val largest = request.copy(timeout = Int.MAX_VALUE.milliseconds)
        assertEquals(largest, decodeRequest(encodeRequest(largest)))
    }
}
