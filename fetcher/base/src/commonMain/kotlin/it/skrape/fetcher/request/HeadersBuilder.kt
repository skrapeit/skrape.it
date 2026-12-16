@file:MustUseReturnValues

package it.skrape.fetcher.request

import it.skrape.SkrapeItDsl

/** Build a fresh header map using the same case-insensitive replacement rules as a request. */
public fun buildHeaders(
    initial: Map<String, String>,
    init: HeadersBuilder.() -> Unit,
): Map<String, String> = HeadersBuilder(initial).apply(init).build()

@SkrapeItDsl
public class HeadersBuilder internal constructor(headers: Map<String, String>) {
    private val values = headers.toMutableMap()

    /** Sets one request header, replacing any previous spelling of the same name. */
    public infix fun String.to(value: Any?) {
        require(value is String) { "Header '$this' requires a String value" }
        values.keys.removeAll { it.equals(this, ignoreCase = true) }
        values[this] = value
    }

    internal fun build(): Map<String, String> = values.toMap()
}
