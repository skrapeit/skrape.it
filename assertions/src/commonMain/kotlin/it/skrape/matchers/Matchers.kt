package it.skrape.matchers

import it.skrape.selects.DocElement

public infix fun Int.toBe(expected: Int): Int =
        this.apply { generalAssertion(this == expected, expected) }

public infix fun String?.toBe(expected: String?): String? =
        this.apply { generalAssertion(this == expected, expected) }

public infix fun String?.toBeNot(expected: String?): String? =
        this.apply { generalAssertion(this != expected, expected, "is not equal to") }

public infix fun String?.toContain(expected: String): String? =
        this.apply { generalAssertion(this?.contains(expected) == true, expected, "contains") }

public infix fun String?.toNotContain(expected: String): String? =
        this.apply { generalAssertion(this?.contains(expected) == false, expected, "does not contain") }

public val String?.isNumeric: String
    get() = matching("""^-?\d+(\.\d+)?$""", "an integer or a decimal")

public val String?.isInteger: String
    get() = matching("""^-?\d+?$""", "an integer")

public val String?.isDecimal: String
    get() = matching("""^\d+\.\d+$""", "a decimal")

public val String?.containsNumeric: String
    get() = matching(""".*-?\d+(\.\d+)?.*""", "text containing a number")

private fun String?.matching(pattern: String, expected: String): String {
    if (this == null) throw AssertionError("Expected $expected, found a missing value")
    if (!matches(pattern.toRegex())) throw AssertionError("Expected $expected, found \"$this\"")
    return this
}

public infix fun List<Any>.toContain(expected: String): List<Any> =
        this.apply { generalAssertion(this.contains(expected), expected, "contains") }

public val List<DocElement>.toBePresent: List<DocElement>
    get() = apply {
        if (isEmpty()) throw AssertionError("Expected at least one match, found 0")
    }

public infix fun List<DocElement>.toBePresentTimes(amount: Int): List<DocElement> = apply {
    if (size != amount) {
        val expected = if (amount == 1) "one match" else "$amount matches"
        throw AssertionError("Expected $expected, found $size")
    }
}

public val List<DocElement>.toBePresentExactlyOnce: List<DocElement>
    get() = this toBePresentTimes 1

public val List<DocElement>.toBePresentExactlyTwice: List<DocElement>
    get() = this toBePresentTimes 2

/** Asserts that an optional lookup found a match and returns the element. */
public val DocElement?.toBePresent: DocElement
    get() = this ?: throw AssertionError("Expected an element, but the selection was empty")

public val List<DocElement>.toBeNotPresent: List<DocElement>
    get() = this toBePresentTimes 0

public val List<Any>.toBeEmpty: List<Any>
    get() = apply {
        if (isNotEmpty()) throw AssertionError("Expected an empty list, found $size items")
    }

public val List<Any>.toBeNotEmpty: List<Any>
    get() = apply {
        if (isEmpty()) throw AssertionError("Expected a non-empty list, found 0 items")
    }
