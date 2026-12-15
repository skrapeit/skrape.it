package it.skrape.test

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import java.io.DataInputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/** Loopback only. No user-supplied host or port is ever dialled by this fixture. */
@Suppress("MagicNumber") // HTTP and SOCKS wire bytes and fixture delays
public class ProxyFixture(
    public val username: String? = null,
    public val password: String? = null,
) : AutoCloseable {
    public class Hit(public val method: String, public val path: String, public val headers: Map<String, String>)

    public val host: String = "127.0.0.1"
    public val url: String = "http://origin.test"
    public val otherUrl: String = "http://other.test"
    public val secureUrl: String = "https://origin.test"
    public val proxyRequests: List<Hit> get() = proxyHits.toList()
    public val originRequests: List<Hit> get() = originHits.toList()
    public val sslContext: SSLContext get() = trust.sslContext()
    public val trustManager: X509TrustManager get() = trust.trustManager

    private val proxyHits = CopyOnWriteArrayList<Hit>()
    private val originHits = CopyOnWriteArrayList<Hit>()
    private val workers = Executors.newCachedThreadPool()
    private val clients = ConcurrentHashMap.newKeySet<Socket>()
    private val bind = InetSocketAddress(host, 0)
    private val origin = HttpServer.create(bind, 0).also { serve(it) }
    private val secure = HttpsServer.create(bind, 0).apply {
        httpsConfigurator = HttpsConfigurator(serverTls.sslContext())
        serve(this)
    }
    private val proxy = ServerSocket().apply { bind(this@ProxyFixture.bind) }
    public val port: Int = proxy.localPort
    public val directUrl: String = "http://$host:${origin.address.port}"
    public val endpoint: String = "http://$host:$port"
    public val socksEndpoint: String = "socks5://$host:$port"

    init {
        workers.execute {
            while (!proxy.isClosed) {
                val socket = try {
                    proxy.accept()
                } catch (error: IOException) {
                    if (!proxy.isClosed) throw error
                    break
                }
                clients.add(socket)
                workers.execute {
                    try {
                        socket.use { handle(it) }
                    } catch (_: IOException) {
                        // Browsers also open speculative connections and cancel in-flight loads.
                    } finally {
                        clients.remove(socket)
                    }
                }
            }
        }
    }

    private fun serve(server: HttpServer) {
        server.executor = workers
        server.createContext("/") { exchange ->
            exchange.use {
                val headers = it.requestHeaders.entries.associate { (key, values) -> key.lowercase() to values.first() }
                originHits.add(Hit(it.requestMethod, it.requestURI.path, headers))
                respond(it)
            }
        }
        server.start()
    }

    private fun respond(exchange: HttpExchange) = with(exchange) {
        var status = 200
        responseHeaders.set("Content-Type", "text/html")
        if (requestHeaders.getFirst("Connection").equals("close", ignoreCase = true)) {
            responseHeaders.set("Connection", "close")
        }
        val content = when (requestURI.path) {
            "/redirect", "/cross" -> {
                status = 302
                responseHeaders.set("Location", if (requestURI.path == "/cross") "$otherUrl/page" else "/page")
                "redirect"
            }
            "/page" -> """<title>Fixture</title><a id="next" href="/result">Next</a>
                <script src="/script.js"></script>"""
            "/script.js" -> {
                responseHeaders.set("Content-Type", "application/javascript")
                """setTimeout(function() {
                     fetch('/data').then(function(r) { return r.text() }).then(function(data) {
                       document.body.insertAdjacentHTML('beforeend', '<p id="ready">' + data + '</p>');
                     });
                   }, 10);"""
            }
            "/result" -> """<p id="result">done</p>"""
            "/unauthorized" -> {
                status = 401
                responseHeaders.set("WWW-Authenticate", "Basic realm=\"origin\"")
                "unauthorized"
            }
            "/slow" -> {
                Thread.sleep(3000)
                "slow"
            }
            else -> "ok"
        }.encodeToByteArray()
        sendResponseHeaders(status, content.size.toLong())
        responseBody.write(content)
    }

    private fun handle(client: Socket) {
        client.soTimeout = 15000
        val input = DataInputStream(client.getInputStream().buffered())
        input.mark(1)
        if (input.read() == 5) {
            socks(client, input)
            return
        }
        input.reset()
        http(client, input)
    }

    private fun http(client: Socket, input: DataInputStream) {
        val output = client.getOutputStream()
        val (method, target) = input.line().split(' ', limit = 3).takeIf { it.size == 3 } ?: return
        val tunnel = method == "CONNECT"
        val uri = URI(if (tunnel) "https://$target" else target)
        val headers = generateSequence { input.line().ifEmpty { null } }
            .associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
        proxyHits.add(Hit(method, if (tunnel) target else uri.path, headers))
        val token = Base64.getEncoder().encodeToString("$username:$password".encodeToByteArray())
        if (username != null && headers["proxy-authorization"] != "Basic $token") {
            output.write("HTTP/1.1 407 Proxy Authentication Required\r\n".encodeToByteArray())
            output.write("Proxy-Authenticate: Basic realm=\"proxy\"$CRLF".encodeToByteArray())
            output.write(CLOSE)
        } else if (uri.host !in HOSTS) {
            output.write("HTTP/1.1 403 Forbidden\r\n".encodeToByteArray())
            output.write(CLOSE)
        } else if (tunnel) {
            output.write("HTTP/1.1 200 Connection Established\r\n\r\n".encodeToByteArray())
            relay(client, input, secure)
        } else {
            val request = buildString {
                val query = uri.rawQuery?.let { "?$it" }.orEmpty()
                append("$method ${uri.rawPath.ifEmpty { "/" }}$query HTTP/1.1\r\n")
                headers.filterKeys { it !in HOP_HEADERS }.forEach { (name, value) -> append("$name: $value\r\n") }
                append("Connection: close\r\n\r\n")
            }
            relay(client, input, origin, request)
        }
    }

    private fun socks(client: Socket, input: DataInputStream) {
        val methods = input.readNBytes(input.readUnsignedByte())
        if (username != null || 0.toByte() !in methods) return
        client.getOutputStream().write(byteArrayOf(5, 0))
        if (!input.readNBytes(4).contentEquals(byteArrayOf(5, 1, 0, 3))) return
        val domain = input.readNBytes(input.readUnsignedByte()).decodeToString()
        val destination = input.readUnsignedShort()
        if (domain in HOSTS && destination in listOf(80, 443)) {
            proxyHits.add(Hit("SOCKS5", "$domain:$destination", emptyMap()))
            client.getOutputStream().write(byteArrayOf(5, 0, 0, 1, 127, 0, 0, 1, 0, 0))
            relay(client, input, if (destination == 443) secure else origin)
        }
    }

    private fun relay(client: Socket, input: DataInputStream, server: HttpServer, prefix: String = "") {
        Socket(host, server.address.port).use { upstream ->
            upstream.soTimeout = 15000
            upstream.getOutputStream().write(prefix.encodeToByteArray())
            workers.execute {
                try {
                    input.copyTo(upstream.getOutputStream())
                    upstream.shutdownOutput()
                } catch (_: IOException) {
                    // Closing either end interrupts this copy.
                }
            }
            upstream.getInputStream().copyTo(client.getOutputStream())
        }
    }

    override fun close() {
        proxy.close()
        clients.forEach(Socket::close)
        origin.stop(0)
        secure.stop(0)
        workers.shutdownNow()
    }

    private companion object {
        const val CRLF = "\r\n"
        val CLOSE = "Content-Length: 0${CRLF}Connection: close$CRLF$CRLF".encodeToByteArray()
        val HOSTS = setOf("origin.test", "other.test")
        val HOP_HEADERS = setOf("proxy-authorization", "proxy-connection", "connection")
        val certificate = HeldCertificate.Builder().addSubjectAlternativeName("origin.test").build()
        val serverTls = HandshakeCertificates.Builder().heldCertificate(certificate).build()
        val trust = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
    }
}

@Suppress("DEPRECATION")
private fun DataInputStream.line(): String = readLine().orEmpty()
