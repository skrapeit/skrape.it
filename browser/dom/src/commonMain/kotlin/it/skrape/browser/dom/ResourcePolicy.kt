package it.skrape.browser.dom

import io.ktor.http.Url
import it.skrape.browser.protocol.Credentials
import it.skrape.browser.protocol.Destination
import it.skrape.browser.protocol.RequestMode
import it.skrape.browser.protocol.ResourceRequest
import it.skrape.fetcher.SkrapeResponse

/** Resource rules for a DOM session. The transport's URL restrictions apply in every mode. */
public enum class ResourcePolicy {
    /** Restrict script reads to the document origin except for explicit external grants. */
    SAME_ORIGIN,

    /**
     * Allow public web embeddings and navigations subject to the caller's URL policy.
     * Enforce CORS for reads and modules. The bundled renderer also checks document CSP.
     * Limit page requests to GET without custom headers or cross-origin credentials.
     */
    BROWSER,

    /**
     * Also permit script-initiated writes, custom headers, CORS preflights and session cookies.
     * Only use for trusted pages and constrain every destination with an explicit URL policy.
     * A transport must handle OPTIONS and must never follow redirects on its own.
     */
    BROWSER_WITH_REQUESTS,
}

internal val Url.serializedOrigin: String
    get() = "${protocol.name}://${host.lowercase()}" + if (port == protocol.defaultPort) "" else ":$port"

internal class ResourceLoad(
    val owner: Url,
    val request: ResourceRequest,
    val policy: ContentPolicy,
    private val extended: Boolean = false,
) {
    private var crossed = false
    private var tainted = false
    val opaque: Boolean get() = crossed && request.mode == RequestMode.NO_CORS
    var headers = request.fetch.headers
        private set
    val sendCredentials: Boolean
        get() = when (request.credentials) {
            Credentials.OMIT -> false
            Credentials.SAME_ORIGIN -> !crossed
            Credentials.INCLUDE -> !crossed || extended
        }
    val useInitialCredentials: Boolean get() = !crossed && sendCredentials
    var crossSite = false
        private set

    fun dropBodyHeaders() {
        headers = headers - setOf("content-type", "content-encoding", "content-language", "content-location")
    }

    val origin: String?
        get() = when {
            !crossed || request.mode != RequestMode.CORS -> null
            tainted -> "null"
            else -> owner.serializedOrigin
        }

    fun permits(target: Url, previous: Url? = null): Boolean {
        if (previous != null && !previous.sameOrigin(target)) {
            if (crossed) tainted = true
            headers = headers - "authorization"
        }
        // Without a public suffix list, only identical scheme and host count as same-site.
        if (owner.protocol != target.protocol || !owner.host.equals(target.host, true)) crossSite = true
        if (!owner.sameOrigin(target)) crossed = true
        val mixedContent = owner.protocol.name == "https" && target.protocol.name == "http"
        val forbiddenOrigin = crossed && request.mode == RequestMode.SAME_ORIGIN
        return !mixedContent && !forbiddenOrigin && policy.allows(request, target, previous != null)
    }

    fun accepts(response: SkrapeResponse): Boolean =
        response.status.code in httpStatus && acceptsOrigin(response)

    private fun acceptsOrigin(response: SkrapeResponse): Boolean {
        if (opaque) {
            // Without a public suffix list, err on the side of isolation for same-site CORP.
            val corp = response.header("Cross-Origin-Resource-Policy")
            return corp != "same-origin" && corp != "same-site"
        }
        return origin?.let { response.grantsAccess(it) } ?: true
    }

    private fun SkrapeResponse.grantsAccess(expected: String): Boolean {
        val allowed = headerValues("Access-Control-Allow-Origin").singleOrNull()?.trim()
        return if (request.credentials == Credentials.INCLUDE) {
            allowed == expected && headerValues("Access-Control-Allow-Credentials").singleOrNull()?.trim() == "true"
        } else {
            allowed == "*" || allowed == expected
        }
    }

    fun usable(response: SkrapeResponse): Boolean {
        // Fetch exposes HTTP errors. Embeddings also need successful status and usable bytes.
        if (request.destination == Destination.FETCH) return true
        val readable = !opaque || request.integrity.isEmpty()
        return readable && response.status.code in successful && validType(response)
    }

    private fun validType(response: SkrapeResponse): Boolean {
        val strict = crossed || request.destination == Destination.MODULE ||
            response.header("X-Content-Type-Options").equals("nosniff", true)
        if (!strict) return true
        val mime = response.contentType?.substringBefore(';')?.trim()?.lowercase()
        return if (request.destination == Destination.STYLE) mime == "text/css" else mime in scriptTypes
    }

    private companion object {
        val httpStatus = 200..599
        val successful = 200..299
        val scriptTypes = setOf(
            "application/javascript", "application/ecmascript", "text/javascript", "text/ecmascript",
            "application/x-javascript", "text/jscript",
        )
    }
}
