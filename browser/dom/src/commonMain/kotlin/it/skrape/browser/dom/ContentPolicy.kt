package it.skrape.browser.dom

import io.ktor.http.URLBuilder
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import io.ktor.http.decodeURLPart
import it.skrape.browser.protocol.Destination
import it.skrape.browser.protocol.PolicyFlag
import it.skrape.browser.protocol.ResourceRequest
import it.skrape.browser.protocol.WorkerWire

/** A list of independently enforced policies. A later policy can only restrict an earlier one. */
internal class ContentPolicy(document: Url, headers: List<String>) {
    private val sources = SourceMatcher(document)
    private val policies = mutableListOf<Map<String, List<String>>>()
    private var remaining = WorkerWire.POLICY_BYTES

    init {
        headers.forEach { add(it) }
    }

    fun add(value: String, meta: Boolean = false) {
        remaining -= value.encodeToByteArray().size
        requireBrowser(remaining >= 0, "CSP size limit exceeded")
        for (raw in value.splitToSequence(',')) {
            val directives = mutableMapOf<String, List<String>>()
            for (part in raw.splitToSequence(';')) {
                val words = part.trim().split(space)
                val name = words.first().lowercase()
                if (name.isEmpty() || name in directives) continue
                if (!meta || name != "sandbox") directives[name] = words.drop(1).map { token ->
                    if (name == "sandbox" || token.lowercase() in keywords) token.lowercase() else token
                }
            }
            if (directives.isEmpty()) continue
            requireBrowser(policies.size < MAX_POLICIES, "CSP policy limit exceeded")
            // An opaque document origin cannot safely be represented by the HTTP origin.
            val sandbox = directives["sandbox"]
            requireBrowser(sandbox == null || "allow-same-origin" in sandbox, "Unsupported CSP sandbox")
            policies.add(directives)
        }
    }

    // Only consult the parent for inline checks when a relevant policy exists.
    fun flags(): String = buildString {
        if (policies.any { it.sources("script-src-elem") != null }) append(PolicyFlag.SCRIPT_ELEMENT)
        if (policies.any { it.sources("style-src-elem") != null }) append(PolicyFlag.STYLE_ELEMENT)
        if (policies.any { it.sources("style-src-attr") != null }) {
            // A page may contain thousands of different style attributes. Only
            // hashes require the actual text to cross the worker boundary.
            val allowed = allowsInline("style-src-attr", "") { false }
            val hashes = allowsInline("style-src-attr", "") { true }
            if (!allowed) append(if (hashes) PolicyFlag.HASHED_STYLE_ATTRIBUTE else PolicyFlag.BLOCK_STYLE_ATTRIBUTES)
        }
        if (policies.any { it.sources("script-src")?.contains("'unsafe-eval'") == false }) append(PolicyFlag.BLOCK_EVAL)
        if (policies.any { policy ->
                policy.sources("script-src")?.none { it == "'unsafe-eval'" || it == "'wasm-unsafe-eval'" } == true
            }) append(PolicyFlag.BLOCK_WASM)
        if (policies.any { "form-action" in it || "sandbox" in it }) append(PolicyFlag.FORM_ACTION)
        if (policies.any { "base-uri" in it }) append(PolicyFlag.BASE_URI)
    }

    private fun Map<String, List<String>>.sources(name: String): List<String>? {
        if (name.startsWith("script-") && get("sandbox")?.contains("allow-scripts") == false) return emptyList()
        return get(name) ?: get(name.removeSuffix("-elem").removeSuffix("-attr")) ?: get("default-src")
    }

    /** Upgrade before matching sources and consulting the caller's destination filter. */
    fun upgrade(url: Url): Url {
        if (url.protocol != URLProtocol.HTTP || policies.none { "upgrade-insecure-requests" in it }) return url
        return URLBuilder(url).apply {
            protocol = URLProtocol.HTTPS
            if (url.port == URLProtocol.HTTP.defaultPort) port = URLProtocol.HTTPS.defaultPort
        }.build()
    }

    fun allows(request: ResourceRequest, target: Url, redirected: Boolean): Boolean {
        val directive = when (request.destination) {
            Destination.FETCH -> "connect-src"
            Destination.STYLE -> "style-src-elem"
            Destination.SCRIPT, Destination.MODULE -> "script-src-elem"
        }
        return policies.all { policy ->
            val list = policy.sources(directive) ?: return@all true
            when {
                directive != "connect-src" && list.matchesNonce(request.nonce) -> true
                directive == "script-src-elem" && list.matchesIntegrity(request.integrity) -> true
                directive == "script-src-elem" && "'strict-dynamic'" in list -> request.dynamic
                else -> list.any { sources.matches(it, target, redirected) }
            }
        }
    }

    fun allowsUrl(name: String, raw: String): Boolean {
        val target = resourceAddress(raw) ?: return false
        return policies.all { policy ->
            val sandboxed = name == "form-action" && policy["sandbox"]?.contains("allow-forms") == false
            !sandboxed && policy[name]?.any { source -> sources.matches(source, target, false) } != false
        }
    }

    fun allowsInline(name: String, nonce: String, hashMatches: (String) -> Boolean): Boolean =
        policies.all { policy ->
            val list = policy.sources(name) ?: return@all true
            val attribute = name.endsWith("-attr")
            when {
                !attribute && list.matchesNonce(nonce) -> true
                (!attribute || "'unsafe-hashes'" in list) && list.any { it.isHash() && hashMatches(it) } -> true
                "'unsafe-inline'" !in list -> false
                name.startsWith("script-") && "'strict-dynamic'" in list -> false
                else -> list.none { it.startsWith("'nonce-", true) || it.isHash() }
            }
        }

    private fun List<String>.matchesIntegrity(integrity: String): Boolean {
        if (integrity.isEmpty()) return false
        val hashes = integrity.split(space).map { "'$it'" }.filter { it.isHash() }
        return hashes.isNotEmpty() && hashes.all { it in this }
    }

    private fun List<String>.matchesNonce(nonce: String) =
        nonce.isNotEmpty() && any { it.startsWith("'nonce-", true) && it.substring("'nonce-".length) == nonce + "'" }

    private fun String.isHash() = startsWith("'sha256-", true) || startsWith("'sha384-", true) ||
        startsWith("'sha512-", true)

    private companion object {
        const val MAX_POLICIES = 32
        val keywords = setOf(
            "'strict-dynamic'", "'unsafe-inline'", "'unsafe-eval'", "'wasm-unsafe-eval'", "'unsafe-hashes'",
        )
        val space = Regex("""\s+""")
    }
}

private class SourceMatcher(private val document: Url) {
    fun matches(source: String, target: Url, redirected: Boolean): Boolean {
        return when {
            source == "*" -> true
            source.equals("'self'", true) -> document.sameOrigin(target) || secureUpgrade(target)
            source.startsWith("'") -> false
            else -> matchesUrl(source, target, redirected)
        }
    }

    private fun secureUpgrade(target: Url): Boolean {
        val upgrade = document.protocol == URLProtocol.HTTP && target.protocol == URLProtocol.HTTPS
        val defaults = document.port == document.protocol.defaultPort && target.port == target.protocol.defaultPort
        return upgrade && document.host.equals(target.host, true) && (defaults || document.port == target.port)
    }

    private fun matchesUrl(source: String, target: Url, redirected: Boolean): Boolean {
        val scheme = when {
            source.endsWith(':') -> source.dropLast(1)
            else -> source.substringBefore("://", document.protocol.name)
        }.lowercase()
        val actual = target.protocol.name
        val schemeMatches = scheme == actual || scheme == "http" && actual == "https"
        if (!schemeMatches || source.endsWith(':')) return schemeMatches
        val hostSource = source.substringAfter("://")
        val hostMatches = matchesAuthority(hostSource.substringBefore('/'), target)
        return hostMatches && (redirected || matchesPath(hostSource, target))
    }

    private fun matchesAuthority(authority: String, target: Url): Boolean {
        val host = authority.substringBefore(':')
        val matchesHost = when {
            host == "*" -> true
            host.startsWith("*.") -> target.host.endsWith(host.drop(1), true)
            else -> target.host.equals(host, true)
        }
        if (!matchesHost) return false
        val port = authority.substringAfter(':', "")
        val expectedPort = if (port.isEmpty()) target.protocol.defaultPort else port.toIntOrNull()
        return port == "*" || expectedPort == target.port ||
            port == "80" && target.protocol.name == "https" && target.port == target.protocol.defaultPort
    }

    private fun matchesPath(hostSource: String, target: Url): Boolean {
        if ('/' !in hostSource) return true
        val path = "/" + hostSource.substringAfter('/').substringBefore('?').substringBefore('#')
        val actual = target.encodedPath.ifEmpty { "/" }.split('/')
        val expected = path.split('/')
        val prefix = path.endsWith('/')
        val count = if (prefix) expected.lastIndex else expected.size
        val lengthMatches = if (prefix) actual.size > count else actual.size == count
        return lengthMatches && (0 until count).all { index ->
            // Compare decoded segments. An encoded slash must never become a path separator.
            try {
                expected[index].decodeURLPart() == actual[index].decodeURLPart()
            } catch (_: IllegalArgumentException) {
                false
            }
        }
    }
}
