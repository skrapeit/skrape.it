package it.skrape.matchers

import it.skrape.fetcher.SkrapeResponse

public fun SkrapeResponse.Status.statusAssertion(value: Boolean, status: SkrapeResponse.Status): SkrapeResponse.Status {
    return this.also { generalAssertion(value, status) }
}

public fun Any?.generalAssertion(value: Boolean, expected: Any?, message: String = "is equal to") {
    if (!value) {
        throw AssertionError("Expected a value that $message ${expected.display()}, found ${display()}")
    }
}

private fun Any?.display(): String = when (this) {
    null -> "a missing value"
    is String -> "\"$this\""
    else -> toString()
}
