package it.skrape.fetcher

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.http.HttpHeaders
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import okhttp3.Credentials
import okhttp3.OkHttpClient
import java.net.InetSocketAddress
import java.net.Proxy

private val clients = ProxyClients()

internal actual suspend fun fetchViaProxy(request: Request, proxy: ProxyConfig): SkrapeResponse =
    clients.fetch(request, proxy)

/** Separate pools keep authenticated tunnels isolated even when two routes use the same host and port. */
internal class ProxyClients(
    private val capacity: Int = 16,
    private val configure: OkHttpClient.Builder.() -> Unit = {},
) : AutoCloseable {
    private class Entry(val client: HttpClient, var users: Int = 0)
    private val cache = LinkedHashMap<Pair<ProxyConfig, Boolean>, Entry>(capacity, 0.75f, true)

    suspend fun fetch(request: Request, proxy: ProxyConfig): SkrapeResponse {
        require(request.headers.keys.none { it.equals(HttpHeaders.ProxyAuthorization, ignoreCase = true) }) {
            "Set proxy credentials on the proxy configuration"
        }
        require(proxy.connectHeaders.isEmpty() || Url(request.url).protocol == URLProtocol.HTTPS) {
            "CONNECT headers require an HTTPS destination"
        }
        val key = proxy to request.followRedirects
        val entry = synchronized(cache) {
            cache.getOrPut(key) { Entry(createClient(key.first, key.second)) }.also {
                it.users++
                if (cache.size > capacity) {
                    cache.remove(cache.keys.first())?.closeIfIdle()
                }
            }
        }
        try {
            return entry.client.fetch(request)
        } finally {
            synchronized(cache) {
                entry.users--
                if (cache[key] !== entry) entry.closeIfIdle()
            }
        }
    }

    override fun close() = synchronized(cache) {
        cache.values.forEach { it.closeIfIdle() }
        cache.clear()
    }

    private fun Entry.closeIfIdle() {
        if (users == 0) client.close()
    }

    private fun createClient(gateway: ProxyConfig, followsRedirects: Boolean) = HttpClient(OkHttp) {
        configureDefaultClient(followsRedirects)
        engine {
            preconfigured = OkHttpClient.Builder()
                .dispatcher(daemonDispatcher())
                .addInterceptor(sendMutationsOnce)
                .apply(configure)
                .apply { routeVia(gateway) }
                .build()
            config { retryOnConnectionFailure(false) }
        }
    }
}

private fun OkHttpClient.Builder.routeVia(config: ProxyConfig) {
    val endpoint = InetSocketAddress.createUnresolved(config.host, config.port)
    when (config.protocol) {
        ProxyProtocol.HTTP -> {
            proxy(Proxy(Proxy.Type.HTTP, endpoint))
            configureProxyHeaders(config)
        }
        ProxyProtocol.SOCKS5 -> {
            if (config.username != null || config.connectHeaders.isNotEmpty()) {
                throw UnsupportedOperationException("The HTTP fetcher supports anonymous SOCKS5 only")
            }
            proxy(Proxy(Proxy.Type.SOCKS, endpoint))
        }
    }
}

private fun OkHttpClient.Builder.configureProxyHeaders(config: ProxyConfig) {
    val credentials = config.username?.let { Credentials.basic(it, requireNotNull(config.password), Charsets.UTF_8) }
    if (credentials == null && config.connectHeaders.isEmpty()) return

    // CONNECT bypasses interceptors. OkHttp asks the proxy authenticator once before sending it.
    proxyAuthenticator { _, response ->
        val challenge = response.header(HttpHeaders.ProxyAuthenticate)
        if (response.request.method != "CONNECT" || challenge != "OkHttp-Preemptive") {
            return@proxyAuthenticator null
        }
        response.request.newBuilder().apply {
            credentials?.let { header(HttpHeaders.ProxyAuthorization, it) }
            config.connectHeaders.forEach { [name, value] -> header(name, value) }
        }.build()
    }
    if (credentials != null) {
        // Send credentials on the forwarding hop only. Keep the original request clean for redirects.
        addNetworkInterceptor { chain ->
            val request = chain.request()
            val forwarded = if (request.isHttps) {
                request
            } else {
                request.newBuilder().header(HttpHeaders.ProxyAuthorization, credentials).build()
            }
            chain.proceed(forwarded)
        }
    }
}
