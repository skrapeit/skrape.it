package it.skrape.browser.protocol

/** Destination is selected by the host. A page fetch must never claim to be an embedding. */
internal enum class Destination { SCRIPT, MODULE, STYLE, FETCH }

internal enum class RequestMode { CORS, SAME_ORIGIN, NO_CORS }

internal enum class Credentials { OMIT, SAME_ORIGIN, INCLUDE }

internal data class ResourceRequest(
    val destination: Destination,
    val mode: RequestMode = RequestMode.CORS,
    val credentials: Credentials = Credentials.SAME_ORIGIN,
    val nonce: String = "",
    val integrity: String = "",
    val dynamic: Boolean = false,
    val fetch: FetchOptions = FetchOptions(),
) {
    fun encode(url: String): String {
        require(listOf(nonce, integrity, url).none { '\n' in it || '\r' in it })
        return listOf(
            destination.name, mode.name, credentials.name, nonce, integrity, dynamic.toString(), url, fetch.encode(),
        ).joinToString("\n")
    }

    companion object {
        private const val URL_INDEX = 6
        private const val FIELDS = URL_INDEX + 2

        fun decode(payload: String): Pair<ResourceRequest, String> {
            val parts = payload.split('\n', limit = FIELDS)
            require(parts.size == FIELDS)
            val request = ResourceRequest(
                Destination.valueOf(parts[0]), RequestMode.valueOf(parts[1]), Credentials.valueOf(parts[2]),
                parts[3], parts[4], parts[5].toBooleanStrict(), FetchOptions.decode(parts.last()),
            )
            require(request.destination != Destination.MODULE || request.mode == RequestMode.CORS)
            require(request.destination == Destination.FETCH || request.fetch == FetchOptions())
            return request to parts[URL_INDEX]
        }
    }
}
