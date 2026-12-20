package it.skrape.browser.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ResourceRequestTest {
    private val url = "https://shop.example.org/search"

    @Test
    fun preservesEmptyAndMultilineBodiesAndColonsInHeaderValues() {
        for (body in listOf(null, "", "+query=🍐\n\nnext")) {
            val options = FetchOptions("POST", mapOf("x-source" to url), body)
            val request = ResourceRequest(Destination.FETCH, credentials = Credentials.INCLUDE, fetch = options)
            assertEquals(request to url, ResourceRequest.decode(request.encode(url)))
        }
    }

    @Test
    fun embeddingsCannotIssueWritesOrLoadModulesWithoutCors() {
        val write = ResourceRequest(Destination.SCRIPT, fetch = FetchOptions("POST"))
        val module = ResourceRequest(Destination.MODULE, RequestMode.NO_CORS)
        for (request in listOf(write, module)) {
            assertFailsWith<IllegalArgumentException> { ResourceRequest.decode(request.encode(url)) }
        }
    }

    @Test
    fun rejectsAmbiguousFieldsAndInvalidMethodsAtTheWorkerBoundary() {
        fun headers(vararg lines: String) = lines.joinToString("\n", prefix = "GET\n", postfix = "\n\n")
        for (message in listOf(
            "GET", "TRACE\n\n", "GET\n\n+body", "HEAD\n\n+body", "POST\n\nbody",
            headers("x:1", "x:2"), headers("x:1\r2"), headers("x without colon"),
        )) {
            assertFailsWith<IllegalArgumentException>(message) { FetchOptions.decode(message) }
        }
    }

    @Test
    fun enforcesSeparateHeaderCountAndByteBudgets() {
        val fields = (1..64).associate { "x-$it" to "v" }
        val max = FetchOptions("PUT", fields, "é".repeat(32 * 1024))
        assertEquals(max, FetchOptions.decode(max.encode()))
        for (oversize in listOf(
            max.copy(headers = fields + ("x-more" to "v")),
            max.copy(headers = mapOf("x-long" to "x".repeat(16 * 1024))),
            max.copy(body = max.body + "x"),
        )) {
            assertFailsWith<IllegalArgumentException> { FetchOptions.decode(oversize.encode()) }
        }
    }
}
