package it.skrape.consumer

import it.skrape.fetcher.HttpFetcher
import it.skrape.fetcher.Request
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFailsWith

class PublishedHttpIosTest {
    @Test
    fun rejectsAnUnsupportedProxyBeforeFetching() = runTest {
        val request = Request(url = "http://127.0.0.1:18765/page").apply { proxy = "http://localhost:8080" }
        assertFailsWith<UnsupportedOperationException> { HttpFetcher.fetch(request) }
    }
}
