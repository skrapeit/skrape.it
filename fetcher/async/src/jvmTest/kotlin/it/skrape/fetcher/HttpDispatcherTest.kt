package it.skrape.fetcher

import com.sun.net.httpserver.HttpServer
import it.skrape.test.ProxyFixture
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import strikt.api.expectThat
import strikt.assertions.isEqualTo
import strikt.assertions.isTrue
import java.net.InetSocketAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class HttpDispatcherTest {
    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    suspend fun `each default client reuses one dispatcher across changing request deadlines`(redirects: Boolean) {
        ProxyFixture().use { site ->
            val request = Request(url = "${site.directUrl}/ok", followRedirects = redirects)
            var dispatchers = 0
            defaultHttpClient(redirects) {
                dispatchers++
                daemonDispatcher()
            }.use { client ->
                repeat(3) { expectThat(client.fetch(request).body).isEqualTo("ok") }
                expectThat(dispatchers).isEqualTo(1)

                // More distinct timeouts than Ktor's OkHttp client cache can hold.
                repeat(30) { index ->
                    val remaining = request.timeout - (index + 1).milliseconds
                    expectThat(client.fetch(request.copy(timeout = remaining)).body).isEqualTo("ok")
                }
                expectThat(dispatchers).isEqualTo(1)
            }
            expectThat(site.originRequests.size).isEqualTo(33)
        }
    }

    @Test
    suspend fun `a pending POST can be cancelled while other deadlines share the client`(): Unit = coroutineScope {
        val received = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val attempts = AtomicInteger()
        val workers = Executors.newFixedThreadPool(2)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = workers
        server.createContext("/write") { exchange ->
            exchange.use {
                it.requestBody.readAllBytes()
                attempts.incrementAndGet()
                received.complete(Unit)
                release.await(10, TimeUnit.SECONDS)
            }
        }
        server.createContext("/read") { exchange -> exchange.use { it.sendResponseHeaders(204, -1) } }
        server.start()
        try {
            val url = "http://127.0.0.1:${server.address.port}"
            val write = Request(url = "$url/write", method = Method.POST, body = "data", timeout = 15.seconds)
            val read = Request(url = "$url/read")
            val pending = async { HttpFetcher.fetch(write) }
            withTimeout(5_000) { received.await() }
            expectThat(HttpFetcher.fetch(read).status.code).isEqualTo(204)
            pending.cancelAndJoin()
            expectThat(pending.isCancelled).isTrue()
            expectThat(HttpFetcher.fetch(read.copy(timeout = write.timeout)).status.code).isEqualTo(204)
            expectThat(attempts.get()).isEqualTo(1)
        } finally {
            release.countDown()
            server.stop(0)
            workers.shutdownNow()
        }
    }
}
