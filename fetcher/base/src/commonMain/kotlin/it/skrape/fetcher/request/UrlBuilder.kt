package it.skrape.fetcher.request

import io.ktor.http.encodeURLParameter
import it.skrape.SkrapeItDsl

@SkrapeItDsl
public class UrlBuilder internal constructor(
    /**
     * Defines the protocol of the URL the request is made against.
     * Defaults to HTTP.
     * @see Protocol for all possible values.
     */
    public var protocol: Protocol = Protocol.HTTP,

    /**
     * Defines the hostname of the URL the request is made against.
     * Defaults to "localhost".
     */
    public var host: String = "localhost",

    /**
     * Defines the port of the URL the request is made against.
     * Defaults to 8080.
     */
    public var port: Int = 8080,

    /**
     * Defines the path of the URL the request is made against.
     */
    public var path: String = "",

    public var fragment: String? = null,
) {

    internal var encodedQuery: String? = null

    /** Append decoded parameters in order, preserving an existing encoded query. */
    public fun queryParam(init: QueryParam.() -> Unit) {
        val added = QueryParam().apply(init).encoded()
        if (added.isNotEmpty()) {
            encodedQuery = if (encodedQuery.isNullOrEmpty()) added else "$encodedQuery&$added"
        }
    }

    /** Replace the entire query. An empty block removes it. */
    public fun replaceQuery(init: QueryParam.() -> Unit) {
        encodedQuery = QueryParam().apply(init).encoded().ifEmpty { null }
    }

    public enum class Protocol(public val value: String) {
        HTTP("http"),
        HTTPS("https"),
        FTP("ftp"),
        FILE("file"),
        ;

        internal fun findOrDefault(value: String): Protocol = entries.find { it.value == value } ?: HTTP
    }

    override fun toString(): String = buildString {
        append("${protocol.value}://")
        append(host)
        append(if (port < 0) "" else ":$port")
        append(if (path.isNotBlank() && !path.startsWith("/")) "/$path" else path)
        encodedQuery?.let { append('?').append(it) }
        append(fragment?.let { "#$it" }.orEmpty())
    }
}

@SkrapeItDsl
public class QueryParam internal constructor() {
    private val parts = mutableListOf<String>()

    /** Null adds a flag. Lists use commas between individually encoded values. */
    public infix fun String.to(value: Any?) {
        val key = encodeURLParameter()
        parts += when (value) {
            null -> key
            is List<*> -> key + "=" + value.joinToString(",") { it.toString().encodeURLParameter() }
            else -> key + "=" + value.toString().encodeURLParameter()
        }
    }

    public operator fun String.unaryPlus() {
        parts += encodeURLParameter()
    }

    internal fun encoded(): String = parts.joinToString("&")

    override fun toString(): String = if (parts.isEmpty()) "" else "?" + encoded()
}
