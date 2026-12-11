package it.skrape.matchers

import it.skrape.core.htmlDocument
import it.skrape.selects.DocElement
import kotlin.test.Test
import kotlin.test.assertFailsWith

class MatchersKtTest {

    private val anInt = 200
    private val aString = "test"
    private val aNullableString: String? = null

    private fun matchingElements(count: Int): List<DocElement> =
        htmlDocument("""<p class="foo">text</p>""".repeat(count)).apply { relaxed = true }.findAll(".foo")

    @Test
    fun toBeIsWorkingTypeSafeForInt() {
        anInt toBe 200
    }

    @Test
    fun toBeIsWorkingTypeSafeForString() {
        aString toBe "test"
    }

    @Test
    fun toBeCanHandleExpectedIsNull() {
        assertFailsWith<AssertionError> {
            "null" toBe null
        }
    }

    @Test
    fun toBeCanHandleActualIsNull() {
        assertFailsWith<AssertionError> {
            aNullableString toBe "foo"
        }
    }

    @Test
    fun toBeIsWorkingTypeSafeForNullString() {
        aNullableString toBe null
    }

    @Test
    fun toNotBeIsWorkingTypeSafeForNullString() {
        aString toBeNot null
    }

    @Test
    fun toContainIsWorkingTypeSafeForString() {
        aString toContain "es"
    }

    @Test
    fun toContainIsThrowingExceptionOnAssertionFailure() {
        assertFailsWith<AssertionError> {
            aString toContain "foo"
        }
    }

    @Test
    fun toNotContainIsWorkingTypeSafeForString() {
        aString toNotContain "foo"
    }

    @Test
    fun toNotContainIsThrowingExceptionOnAssertionFailure() {
        assertFailsWith<AssertionError> {
            aString toNotContain "es"
        }
    }

    @Test
    fun toContainIsWorkingWithLists() {
        listOf("foo", "bar") toContain "bar"
    }

    @Test
    fun toContainOnListsIsThrowingExceptionOnAssertionFailure() {
        assertFailsWith<AssertionError> {
            listOf("foo", "bar") toContain "schnitzel"
        }
    }

    @Test
    fun toBePresentCanHandleMultiplePresentsOfMatchingElements() {
        val elements = matchingElements(2)
        elements.toBePresent
    }

    @Test
    fun toBePresentCanHandleSingleOccurrenceOfMatchingElements() {
        val elements = matchingElements(1)
        elements.toBePresent
    }

    @Test
    fun toBePresentIsThrowingExceptionIfNoElementsMatches() {
        val elements = matchingElements(0)
        assertFailsWith<AssertionError> {
            elements.toBePresent
        }
    }

    @Test
    fun toBePresentCanHandleSingleOccurrenceOfAnElement() {
        val element = matchingElements(1).first()
        element.toBePresent
    }

    @Test
    fun toBePresentIsThrowingExceptionIfNoElementMatches() {
        val element = htmlDocument("").apply { relaxed = true }.findFirst(".foo")
        assertFailsWith<AssertionError> {
            element.toBePresent
        }
    }

    @Test
    fun toBeNotPresentCanHandleNonExistentElements() {
        val elements = matchingElements(0)
        elements.toBeNotPresent
    }

    @Test
    fun toBeNotPresentIsThrowingExceptionOnSingleOccurrenceOfMatchingElements() {
        val elements = matchingElements(1)
        assertFailsWith<AssertionError> {
            elements.toBeNotPresent
        }
    }

    @Test
    fun toBeNotPresentIsThrowingExceptionOnMultiplePresentsOfMatchingElements() {
        val elements = matchingElements(2)
        assertFailsWith<AssertionError> {
            elements.toBeNotPresent
        }
    }

    @Test
    fun toBeEmptyCanHandleEmptyList() {
        emptyList<Any>().toBeEmpty
    }

    @Test
    fun toBeEmptyIsThrowingExceptionNonEmptyList() {
        assertFailsWith<AssertionError> {
            listOf(1, 2, 3).toBeEmpty
        }
    }

    @Test
    fun toBeNotEmptyCanHandleNonEmptyList() {
        listOf(1, 2, 3).toBeNotEmpty
    }

    @Test
    fun toBeNotEmptyIsThrowingExceptionEmptyList() {
        assertFailsWith<AssertionError> {
            emptyList<Any>().toBeNotEmpty
        }
    }

    @Test
    fun isNumericWillThrowAssertionIfAStringIsNull() {
        assertFailsWith<AssertionError> {
            null.isNumeric
        }
    }

    @Test
    fun isNumericWillNotThrowAssertionIfAStringIsAnInteger() {
        "42".isNumeric
    }

    @Test
    fun isNumericWillNotThrowAssertionIfAStringIsADecimal() {
        "34211.535456".isNumeric
    }

    @Test
    fun isNumericWillThrowAssertionIfAStringContainsAnInteger() {
        assertFailsWith<AssertionError> {
            "$-foo11%bar/".isNumeric
        }
    }

    @Test
    fun isNumericWillThrowAssertionIfAStringContainsADecimal() {
        assertFailsWith<AssertionError> {
            "$-foo11.5%bar/".isNumeric
        }
    }

    @Test
    fun isIntegerWillThrowAssertionIfAStringIsNull() {
        assertFailsWith<AssertionError> {
            null.isInteger
        }
    }

    @Test
    fun isIntegerWillNotThrowAssertionIfAStringIsAnInteger() {
        "42".isInteger
    }

    @Test
    fun isIntegerWillThrowAssertionIfAStringIsADecimal() {
        assertFailsWith<AssertionError> {
            "34211.535456".isInteger
        }
    }

    @Test
    fun isIntegerWillThrowAssertionIfAStringContainsAnInteger() {
        assertFailsWith<AssertionError> {
            "$-foo11%bar/".isInteger
        }
    }

    @Test
    fun isIntegerWillThrowAssertionIfAStringContainsADecimal() {
        assertFailsWith<AssertionError> {
            "$-foo11.5%bar/".isInteger
        }
    }

    @Test
    fun isDecimalWillThrowAssertionIfAStringIsNull() {
        assertFailsWith<AssertionError> {
            null.isDecimal
        }
    }

    @Test
    fun isDecimalWillThrowAssertionIfAStringIsAnInteger() {
        assertFailsWith<AssertionError> {
            "42".isDecimal
        }
    }

    @Test
    fun isDecimalWillNotThrowAssertionIfAStringIsADecimal() {
        "34211.535456".isDecimal
    }

    @Test
    fun isDecimalWillThrowAssertionIfAStringContainsAnInteger() {
        assertFailsWith<AssertionError> {
            "$-foo11%bar/".isDecimal
        }
    }

    @Test
    fun isDecimalWillThrowAssertionIfAStringContainsADecimal() {
        assertFailsWith<AssertionError> {
            "$-foo11.5%bar/".isDecimal
        }
    }

    @Test
    fun containsNumericWillThrowAssertionIfAStringIsNull() {
        assertFailsWith<AssertionError> {
            null.containsNumeric
        }
    }

    @Test
    fun containsNumericWillNotThrowAssertionIfAStringIsAnInteger() {
        "42".containsNumeric
    }

    @Test
    fun containsNumericWillNotThrowAssertionIfAStringIsADecimal() {
        "34211.535456".containsNumeric
    }

    @Test
    fun containsNumericWillNotThrowAssertionIfAStringContainsAnInteger() {
        "$-foo11%bar/".containsNumeric
    }

    @Test
    fun containsNumericWillNotThrowAssertionIfAStringContainsADecimal() {
        "$-foo11.5%bar/".containsNumeric
    }

    @Test
    fun containsNumericWillThrowAssertionIfAStringNotContainsANumber() {
        assertFailsWith<AssertionError> {
            "$-foo%bar/".containsNumeric
        }
    }
}
