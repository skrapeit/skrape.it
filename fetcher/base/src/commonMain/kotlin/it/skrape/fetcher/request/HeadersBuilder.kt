package it.skrape.fetcher.request

import it.skrape.SkrapeItDsl

@SkrapeItDsl
public class HeadersBuilder internal constructor(headers: Map<String, String>) {
    private val values = headers.toMutableMap()

    /** Sets one request header, replacing any previous spelling of the same name. */
    public infix fun String.to(value: String) {
        values.keys.removeAll { it.equals(this, ignoreCase = true) }
        values[this] = value
    }

    internal fun build(): Map<String, String> = values.toMap()
}
