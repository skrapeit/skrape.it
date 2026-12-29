package it.skrape.cli

import io.ktor.client.HttpClient
import io.ktor.client.engine.ProxyBuilder
import io.ktor.client.engine.curl.Curl
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.http.Url
import io.ktor.network.selector.SelectorManager
import io.ktor.network.sockets.*
import io.ktor.utils.io.*
import it.skrape.fetcher.HttpFetcher
import it.skrape.fetcher.Request
import it.skrape.fetcher.SkrapeResponse
import kotlinx.coroutines.*
import kotlinx.cinterop.ExperimentalForeignApi
import platform.posix.unsetenv

/**
 * Curl's DNS and proxy environment must never be able to change the approved endpoint.
 * Give the library a single-origin, single-run socket gate. Only the numeric address
 * chosen by the grant is dialled. Curl still owns TLS, SNI and the HTTP exchange.
 */
@OptIn(ExperimentalForeignApi::class)
internal suspend fun <T> withConnectionGrant(
    destination: Url,
    address: String,
    received: (Int) -> Unit,
    run: suspend (suspend (Request) -> SkrapeResponse) -> T,
): T {
    // libcurl respects no_proxy even with an explicit proxy. This is a one-shot CLI process.
    for (name in listOf("NO_PROXY", "no_proxy", "SSLKEYLOGFILE")) check(unsetenv(name) == 0)
    return SelectorManager(Dispatchers.IO).use { selector ->
        aSocket(selector).tcp().bind("127.0.0.1", 0).use { gate ->
            gatedClient(gate.localAddress.port(), received).use { client ->
                val fetcher = HttpFetcher.withClient(client)
                run { request ->
                    coroutineScope {
                        val tunnel = launch(Dispatchers.IO) {
                            gate.accept().use { socket -> socket.forward(selector, destination, address) }
                        }
                        try {
                            fetcher.fetch(request)
                        } finally {
                            tunnel.cancel()
                        }
                    }
                }
            }
        }
    }
}

private fun gatedClient(port: Int, received: (Int) -> Unit): HttpClient = HttpClient(Curl) {
    followRedirects = false
    install(HttpTimeout)
    install(createClientPlugin("ObservedStatus") {
        onResponse { response -> received(response.status.value) }
    })
    engine {
        proxy = ProxyBuilder.socks("127.0.0.1", port)
        caInfo = caBundle()
    }
}

// Ktor Curl requests SOCKS5 with remote resolution. Accept only the granted name and
// port. No destination supplied over this socket is used to resolve or open a connection.
private suspend fun Socket.forward(selector: SelectorManager, grant: Url, address: String) {
    val input = openReadChannel()
    val output = openWriteChannel(autoFlush = true)
    require(input.octet() == 5)
    val methods = ByteArray(input.octet())
    input.readFully(methods)
    require(0.toByte() in methods)
    output.writeFully(byteArrayOf(5, 0))
    require(input.octet() == 5 && input.octet() == 1 && input.octet() == 0 && input.octet() == 3)
    val name = ByteArray(input.octet())
    input.readFully(name)
    require(name.decodeToString() == grant.host && input.octet() * 256 + input.octet() == grant.port)
    aSocket(selector).tcp().connect(address, grant.port).use { upstream ->
        output.writeFully(byteArrayOf(5, 0, 0, 1, 0, 0, 0, 0, 0, 0))
        coroutineScope {
            val upload = launch { input.copyTo(upstream.openWriteChannel(autoFlush = true)) }
            try {
                upstream.openReadChannel().copyTo(output)
            } finally {
                upload.cancel()
            }
        }
    }
}

private suspend fun ByteReadChannel.octet(): Int = readByte().toInt() and 255
