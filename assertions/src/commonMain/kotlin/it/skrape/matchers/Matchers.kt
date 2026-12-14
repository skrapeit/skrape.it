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
    get() = this?.apply {
        generalAssertion(
            this.matches("""^-?\d+(\.\d+)?$""".toRegex()), "'$this'", "is an integer or a decimal")
    }?: throw AssertionError("expect text to be a numeric but it was 'null'")

public val String?.isInteger: String
    get() = this?.apply {
        generalAssertion(
            this.matches("""^-?\d+?$""".toRegex()), "'$this'", "is an integer")
    } ?: throw AssertionError("expect text to be an integer but it was 'null'")

public val String?.isDecimal: String
    get() = this?.apply {
        generalAssertion(
            this.matches("""^\d+\.\d+$""".toRegex()), "'$this'", "is a decimal")
    } ?: throw AssertionError("expect text to be a decimal but it was 'null'")

public val String?.containsNumeric: String
    get() = this?.apply {
        generalAssertion(
            this.matches(""".*-?\d+(\.\d+)?.*""".toRegex()), "'$this'", "contains an integer or a decimal")
    }?: throw AssertionError("expect text to contain a numeric but it was 'null'")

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
