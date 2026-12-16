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

private val integer = Regex("-?[0-9]+")
private val decimal = Regex("""-?[0-9]+\.[0-9]+""")
private val numeric = Regex("""-?[0-9]+(\.[0-9]+)?""")

/** Matches an integer or decimal with an optional leading minus. */
public val String?.isNumeric: String
    get() = matching("an integer or a decimal", numeric::matches)

public val String?.isInteger: String
    get() = matching("an integer", integer::matches)

/** Requires digits on both sides of the decimal point and allows a leading minus. */
public val String?.isDecimal: String
    get() = matching("a decimal", decimal::matches)

/** Matches text containing at least one ASCII digit, including multiline text. */
public val String?.containsNumeric: String
    get() = matching("text containing a number") { text -> text.any { it in '0'..'9' } }

private inline fun String?.matching(expected: String, matches: (String) -> Boolean): String {
    if (this == null) throw AssertionError("Expected $expected, found a missing value")
    if (!matches(this)) throw AssertionError("Expected $expected, found \"$this\"")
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
