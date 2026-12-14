package it.skrape.consumer

import it.skrape.*
import it.skrape.fetcher.*
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class PublishedImportsTest {
    @Test
    fun acceptsBothWildcardImports() = runTest {
        assertEquals(1, skrape { 1 })
        assertEquals(2, skrape(AsyncFetcher) { 2 })
    }
}
