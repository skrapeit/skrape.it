package it.skrape.matchers

import it.skrape.fetcher.SkrapeResponse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class StatusMatchersKtTest {

    private val specificStatuses = HttpStatus.entries.filterNot { "xx" in it.name }

    @Test
    fun matchesExactHttpStatuses() {
        for (status in specificStatuses) {
            val actual = status.toStatus() toBe status
            actual.copy(code = 999) toBeNot status
            assertEquals(status.toStatus(), actual)
        }
    }

    @Test
    fun failsWhenTheStatusCodeDiffers() {
        for (status in specificStatuses) {
            assertFailsWith<AssertionError>(status.name) {
                SkrapeResponse.Status(status.code + 1, status.message) toBe status
            }
        }
    }

    @Test
    fun treatsTheReasonPhraseAsIndependentFromTheStatusCode() {
        val expected = HttpStatus.`200_OK`
        for (message in listOf("", "Different reason phrase")) {
            val actual = SkrapeResponse.Status(200, message)

            assertEquals(actual, actual toBe expected)
            assertFailsWith<AssertionError> { actual toBeNot expected }
        }
    }

    @Test
    fun matchesStatusFamiliesByTheirHundredsDigit() {
        for (status in HttpStatus.entries.filter { "xx" in it.name }) {
            val first = status.code * 100
            SkrapeResponse.Status(first, "") toBe status
            SkrapeResponse.Status(first + 99, "") toBe status
            SkrapeResponse.Status(status.code, "") toBeNot status
            SkrapeResponse.Status(first * 10, "") toBeNot status
        }
    }

    @Test
    fun distinguishesInformationalStatusCodes() {
        SkrapeResponse.Status(102, "") toBe HttpStatus.`102_Processing`
        SkrapeResponse.Status(102, "") toBeNot HttpStatus.`103_Early_Hints`
        SkrapeResponse.Status(103, "") toBe HttpStatus.`103_Early_Hints`
    }
}
