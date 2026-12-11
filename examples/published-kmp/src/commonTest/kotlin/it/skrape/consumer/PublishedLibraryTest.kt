package it.skrape.consumer

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class PublishedLibraryTest {
    @Test
    fun parsesHtml() {
        assertEquals("Published library", parseTitle("<title>Published library</title>"))
    }

    @Test
    fun fetchesHtml() = runTest {
        assertEquals("Published library", fetchTitle("http://127.0.0.1:18765/page"))
    }
}
