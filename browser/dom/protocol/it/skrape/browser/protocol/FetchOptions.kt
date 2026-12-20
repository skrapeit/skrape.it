package it.skrape.browser.protocol

/** One bounded text request. Header fields are line-delimited, the final body can contain newlines. */
internal data class FetchOptions(
    val method: String = "GET",
    val headers: Map<String, String> = emptyMap(),
    val body: String? = null,
) {
    fun encode(): String = buildString {
        appendLine(method)
        for ((name, value) in headers) appendLine("$name:$value")
        appendLine()
        if (body != null) append('+').append(body)
    }

    companion object {
        private const val MAX_FIELDS = 64
        private const val MAX_HEADERS = 16 * 1024
        private const val MAX_BODY = 64 * 1024
        private val token = Regex("[a-z0-9!#$%&'*+.^_`|~-]+")

        fun decode(raw: String): FetchOptions {
            val end = raw.indexOf("\n\n")
            require(end in 1..MAX_HEADERS)
            val lines = raw.substring(0, end).split('\n', limit = MAX_FIELDS + 2)
            require(lines.size <= MAX_FIELDS + 1)
            val method = lines.first()
            require(method in setOf("GET", "HEAD", "POST", "PUT", "DELETE", "PATCH", "OPTIONS"))
            val headers = buildMap {
                for (line in lines.drop(1)) {
                    val name = line.substringBefore(':')
                    val value = line.substringAfter(':').trim(' ', '\t')
                    require(':' in line && token.matches(name) && value.all { it == '\t' || it in ' '..'~' })
                    require(put(name, value) == null)
                }
            }
            val payload = raw.substring(end + 2)
            val body = if (payload.isEmpty()) null else {
                require(payload.startsWith('+') && method != "GET" && method != "HEAD")
                payload.drop(1).also { require(it.encodeToByteArray().size <= MAX_BODY) }
            }
            return FetchOptions(method, headers, body)
        }
    }
}
