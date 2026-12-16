package it.skrape.fetcher

import it.skrape.SkrapeItDsl

/**
 * The HTTP response, including the final URL used to resolve relative links.
 * [contentType] is null when the response has no Content-Type header.
 */
@Suppress("LongParameterList")
@SkrapeItDsl
public class SkrapeResponse(
    public val body: String,
    public val status: Status,
    public val contentType: String?,
    headers: Map<String, List<String>>,
    public val baseUri: String = "",
    cookies: List<Cookie>,
) {
    public val headers: Map<String, List<String>> = headers.mapValues { it.value.toList() }
    public val cookies: List<Cookie> = cookies.toList()

    /** Returns the first value of the header matching [name] case-insensitively, or null if absent. */
    public infix fun header(name: String): String? =
        headers.entries.firstNotNullOfOrNull { (val key, val value) ->
            if (key.equals(name, ignoreCase = true)) value.firstOrNull() else null
        }

    /** Returns all available values for a header, matching its name case-insensitively. */
    public fun headerValues(name: String): List<String> = buildList {
        for ((val key, val value) in headers) {
            if (key.equals(name, ignoreCase = true)) addAll(value)
        }
    }

    public fun <T> status(init: Status.() -> T): T = status.init()

    @SkrapeItDsl
    public data class Status(
        val code: Int,
        val message: String,
    )
}
