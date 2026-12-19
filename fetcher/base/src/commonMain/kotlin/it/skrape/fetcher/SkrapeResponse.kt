package it.skrape.fetcher

import it.skrape.SkrapeItDsl

/**
 * The HTTP response, including the final URL used to resolve relative links.
 * [contentType] is null when the response has no Content-Type header.
 */
@Suppress("LongParameterList")
@SkrapeItDsl
public class SkrapeResponse(
    body: String,
    public val status: Status,
    public val contentType: String?,
    headers: Map<String, List<String>>,
    public val baseUri: String = "",
    cookies: List<Cookie>,
) {
    private class BinaryPayload(source: ByteArray) {
        val bytes = source.copyOf()
        val text by lazy { bytes.decodeToString() }
    }

    private var binary: BinaryPayload? = null

    /** Decoded text. The UTF-8 view of a binary payload is only created on first access. */
    public val body: String = body
        get() = binary?.text ?: field

    public companion object {
        /** Snapshot a binary payload. [body] remains available as a UTF-8 text view. */
        @Suppress("LongParameterList")
        public fun binary(
            binaryBody: ByteArray,
            status: Status,
            contentType: String?,
            headers: Map<String, List<String>>,
            baseUri: String = "",
            cookies: List<Cookie>,
        ): SkrapeResponse = SkrapeResponse("", status, contentType, headers, baseUri, cookies).apply {
            binary = BinaryPayload(binaryBody)
        }
    }

    /** A fresh copy of the original binary payload, or null for a response supplied as text. */
    public val binaryBody: ByteArray? get() = binary?.bytes?.copyOf()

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
