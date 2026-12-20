package it.skrape.browser.dom

import io.ktor.http.Url
import it.skrape.browser.protocol.Credentials
import it.skrape.browser.protocol.Destination
import it.skrape.browser.protocol.RequestMode
import it.skrape.browser.protocol.ResourceRequest
import it.skrape.fetcher.SkrapeResponse

/** Resource rules for a DOM session. The transport's URL restrictions apply in both modes. */
public enum class ResourcePolicy {
    /** Restrict script reads to the document origin except for explicit external grants. */
    SAME_ORIGIN,

    /**
     * Allow public web embeddings and navigations subject to the caller's URL policy.
     * Enforce CORS for reads and modules. The bundled renderer also checks document CSP.
     * Does not implement arbitrary request headers, preflight or cross-origin credentials.
     */
    BROWSER,
}

internal val Url.serializedOrigin: String
    get() = "${protocol.name}://${host.lowercase()}" + if (port == protocol.defaultPort) "" else ":$port"

internal class ResourceLoad(
    val owner: Url,
    val request: ResourceRequest,
    val policy: ContentPolicy,
) {
    private var crossed = false
    private var tainted = false
    val opaque: Boolean get() = crossed && request.mode == RequestMode.NO_CORS
    val sendCredentials: Boolean get() = !crossed && request.credentials != Credentials.OMIT
    val origin: String?
        get() = when {
            !crossed || request.mode != RequestMode.CORS -> null
            tainted -> "null"
            else -> owner.serializedOrigin
        }

    fun permits(target: Url, previous: Url? = null): Boolean {
        if (previous != null && crossed && !previous.sameOrigin(target)) tainted = true
        if (!owner.sameOrigin(target)) crossed = true
        val mixedContent = owner.protocol.name == "https" && target.protocol.name == "http"
        val forbiddenOrigin = crossed && request.mode == RequestMode.SAME_ORIGIN
        return !mixedContent && !forbiddenOrigin && policy.allows(request, target, previous != null)
    }

    fun accepts(response: SkrapeResponse): Boolean {
        // A transport can return a network error (status zero) for an unavailable subresource.
        if (response.status.code !in 200..599) return false
        if (opaque) {
            // Without a public suffix list, err on the side of isolation for same-site CORP.
            val corp = response.header("Cross-Origin-Resource-Policy")
            return corp != "same-origin" && corp != "same-site"
        }
        return origin?.let { expected ->
            val allowed = response.headerValues("Access-Control-Allow-Origin").singleOrNull()?.trim()
            if (request.credentials != Credentials.INCLUDE) {
                allowed == "*" || allowed == expected
            } else {
                allowed == expected &&
                    response.headerValues("Access-Control-Allow-Credentials").singleOrNull()?.trim() == "true"
            }
        } ?: true
    }

    fun usable(response: SkrapeResponse): Boolean {
        if (request.destination == Destination.FETCH) return true
        val readable = !opaque || request.integrity.isEmpty()
        return readable && response.status.code in successful && validType(response)
    }

    private fun validType(response: SkrapeResponse): Boolean {
        val mime = response.contentType?.substringBefore(';')?.trim()?.lowercase()
        val strict = response.header("X-Content-Type-Options").equals("nosniff", true)
        return when (request.destination) {
            Destination.STYLE -> !crossed && !strict || mime == "text/css"
            Destination.MODULE -> mime in scriptTypes
            Destination.SCRIPT -> !crossed && !strict || mime in scriptTypes
            Destination.FETCH -> true
        }
    }

    private companion object {
        val successful = 200..299
        val scriptTypes = setOf(
            "application/javascript", "application/ecmascript", "text/javascript", "text/ecmascript",
            "application/x-javascript", "text/jscript",
        )
    }
}
