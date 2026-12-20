package it.skrape.browser.protocol

/** One bounded text request. Header fields are line-delimited, the final body can contain newlines. */
internal data class FetchOptions(
    val method: String = "GET",
    val headers: Map<String, String> = emptyMap(),
    val body: String? = null,
) {
    fun encode(): String = buildString {
        appendLine(method)
        for ([name, value] in headers) appendLine("$name:$value")
        appendLine()
        if (body != null) append('+').append(body)
    }

    companion object {
        private const val MAX_FIELDS = 64
        private const val MAX_HEADERS = 16 * 1024
        private const val MAX_BODY = 64 * 1024
        private val token = Regex("[a-z0-9!#$%&'*+.^_`|~-]+")

        private val methods = setOf("GET", "HEAD", "POST", "PUT", "DELETE", "PATCH", "OPTIONS")

        fun decode(raw: String): FetchOptions {
            val end = raw.indexOf("\n\n")
            require(end in 1..MAX_HEADERS)
            val lines = raw.substring(0, end).split('\n', limit = MAX_FIELDS + 2)
            require(lines.size <= MAX_FIELDS + 1)
            val method = lines.first()
            require(method in methods)
            val headers = parseHeaders(lines.drop(1))
            val body = parseBody(method, raw.substring(end + 2))
            return FetchOptions(method, headers, body)
        }

        private fun parseHeaders(lines: List<String>) = buildMap {
            for (line in lines) {
                val name = line.substringBefore(':')
                val value = line.substringAfter(':').trim(' ', '\t')
                require(':' in line && token.matches(name))
                require(value.all { it == '\t' || it in ' '..'~' })
                require(put(name, value) == null)
            }
        }

        private fun parseBody(method: String, payload: String): String? {
            if (payload.isEmpty()) return null
            require(payload.startsWith('+') && method != "GET" && method != "HEAD")
            val body = payload.drop(1)
            require(body.encodeToByteArray().size <= MAX_BODY)
            return body
        }
    }
}
