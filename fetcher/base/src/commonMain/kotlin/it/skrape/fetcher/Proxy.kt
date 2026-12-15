package it.skrape.fetcher

import it.skrape.SkrapeItDsl
import it.skrape.fetcher.request.HeadersBuilder
import it.skrape.fetcher.request.buildHeaders

public enum class ProxyProtocol { HTTP, SOCKS5 }

/** Reusable route. A gateway may encode routing and session information in the username. */
@ConsistentCopyVisibility
public data class ProxyConfig internal constructor(
    val protocol: ProxyProtocol,
    val host: String,
    val port: Int,
    val username: String?,
    val password: String?,
    private val tunnelHeaders: Map<String, String>,
) {
    public val endpoint: String
        get() = "${protocol.name.lowercase()}://${if (':' in host) "[$host]" else host}:$port"

    /** A snapshot of headers for the CONNECT handshake only. */
    public val connectHeaders: Map<String, String> get() = tunnelHeaders.toMap()

    override fun toString(): String = "ProxyConfig($endpoint)"
}

/** All three setters replace the entire route. Assign null to clear a selection. */
public interface ProxyRequest {
    public var proxyConfig: ProxyConfig?

    /** The endpoint, without credentials. Use the builder for authenticated proxies. */
    public var proxy: String?
        get() = proxyConfig?.endpoint
        set(value) {
            proxyConfig = value?.let(::parseProxy)
        }

    public fun proxy(config: ProxyConfig) {
        proxyConfig = config
    }

    public fun proxy(init: ProxyBuilder.() -> Unit) {
        proxyConfig = proxyConfig(init)
    }
}

public fun proxyConfig(init: ProxyBuilder.() -> Unit): ProxyConfig = ProxyBuilder().apply(init).build()

@SkrapeItDsl
public class ProxyBuilder internal constructor() {
    public var protocol: ProxyProtocol = ProxyProtocol.HTTP
    public var host: String = ""
    public var port: Int = 0
    public var username: String? = null
    public var password: String? = null
    private var headers = emptyMap<String, String>()

    /** Only available for HTTPS destinations on transports with a dedicated CONNECT hook. */
    public fun connectHeaders(init: HeadersBuilder.() -> Unit) {
        headers = buildHeaders(headers, init)
    }

    internal fun build(): ProxyConfig {
        val name = host.removeSurrounding("[", "]")
        val valid = if (':' in name) validIpv6(name) else name == host && name.length <= MAX_HOST && HOST.matches(name)
        require(valid) { "Invalid proxy host" }
        require(port in 1..MAX_PORT) { "Expected a proxy port in 1..$MAX_PORT" }
        val user = username
        val secret = password
        require((user == null) == (secret == null)) { "Supply both proxy username and password" }
        require(user == null || (user.isNotBlank() && ':' !in user && user.none(Char::isISOControl))) {
            "Invalid proxy username"
        }
        require(secret == null || secret.none(Char::isISOControl)) { "Invalid proxy password" }
        require(headers.isEmpty() || protocol == ProxyProtocol.HTTP) { "CONNECT headers require an HTTP proxy" }
        headers.forEach { (key, value) ->
            require(HEADER_NAME.matches(key) && key.lowercase() !in RESERVED && value.all { it in ' '..'~' }) {
                "Invalid or reserved CONNECT header"
            }
        }
        return ProxyConfig(protocol, name, port, user, secret, headers)
    }
}

private val PROXY_URL = Regex("""(http|socks5)://([^/?#@\s]+):([0-9]{1,5})/?""", RegexOption.IGNORE_CASE)
private const val MAX_PORT = 65535
private const val MAX_HOST = 254
private const val IPV6_GROUPS = 8
private val IPV6_GROUP = Regex("[0-9A-Fa-f]{1,4}")
private const val LABEL = "[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?"
private val HOST = Regex("""$LABEL(?:\.$LABEL)*\.?""")
private val HEADER_NAME = Regex("""[A-Za-z0-9!#$%&'*+.^_`|~-]+""")
private val RESERVED = setOf(
    "host", "authorization", "cookie", "proxy-authorization", "proxy-authenticate", "proxy-connection",
    "connection", "content-length", "transfer-encoding", "upgrade", "keep-alive", "trailer", "te", "expect",
)

private fun parseProxy(value: String): ProxyConfig {
    val [scheme, address, number] = PROXY_URL.matchEntire(value)?.destructured
        ?: throw IllegalArgumentException("Expected a proxy URL with scheme, host and port only")
    require(':' !in address || (address.startsWith('[') && address.endsWith(']'))) {
        "An IPv6 proxy address in a URL must be enclosed in brackets"
    }
    return proxyConfig {
        protocol = ProxyProtocol.valueOf(scheme.uppercase())
        host = address
        port = number.toInt()
    }
}

private fun validIpv6(host: String): Boolean {
    val halves = host.split("::")
    val groups = halves.filter(String::isNotEmpty).flatMap { it.split(':') }
    val size = if (halves.size == 1) groups.size == IPV6_GROUPS else halves.size == 2 && groups.size < IPV6_GROUPS
    return size && groups.all(IPV6_GROUP::matches)
}
