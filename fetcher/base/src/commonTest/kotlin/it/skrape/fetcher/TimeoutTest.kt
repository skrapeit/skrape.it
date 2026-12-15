package it.skrape.fetcher

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Duration
import kotlin.time.Duration.Companion.microseconds
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class TimeoutTest {
    @Test
    fun validatesTheFullRangeWithoutRoundingOrOverflow() {
        assertEquals(5.seconds, Request().timeout)
        assertEquals(1, requestTimeoutMillis(1.milliseconds))
        assertEquals(Int.MAX_VALUE, requestTimeoutMillis(Int.MAX_VALUE.milliseconds))
        val invalid = listOf(
            Duration.ZERO,
            (-1).seconds,
            Duration.INFINITE,
            -Duration.INFINITE,
            1.microseconds,
            1_500.microseconds,
            Int.MAX_VALUE.milliseconds + 1.milliseconds,
        )
        invalid.forEach { timeout ->
            assertFailsWith<IllegalArgumentException> { requestTimeoutMillis(timeout) }
        }
    }
}
