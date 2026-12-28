package it.skrape.consumer

import io.ktor.client.HttpClient
import io.ktor.client.plugins.SendCountExceedException
import io.ktor.client.plugins.api.createClientPlugin
import it.skrape.SkrapeTimeoutException
import it.skrape.fetcher.*
import kotlinx.coroutines.*
import kotlin.time.Duration.Companion.seconds

internal expect fun fixtureClient(certificates: String): HttpClient
internal expect val desktopNative: Boolean
internal expect fun threadCount(): Int?

/** A consumer of the staged coordinates. The loopback server checks connections and request counts. */
fun main(args: Array<String>) = runBlocking {
    val (origin, secure, certificates) = args
    checkResponses(origin)
    checkRedirects(origin)
    checkMutations(origin)
    checkInjectedFailures(origin, secure)
    checkTlsAndOwnership(origin, secure, certificates)
    checkLimits(origin, HttpFetcher)
    checkWorkers(origin)
    println("HTTP consumer passed")
}

private suspend fun checkWorkers(origin: String) {
    // Sample after warm-up. A per-transfer Curl client leaked one thread per request.
    val baseline = threadCount() ?: return
    repeat(32) {
        check(HttpFetcher.fetch(Request(url = "$origin/worker")).body == "ok")
    }
    val finalCount = checkNotNull(threadCount())
    check(finalCount <= baseline + 8) { "Linux thread count grew from $baseline to $finalCount" }
}

private suspend fun checkResponses(origin: String) {
    val direct = HttpFetcher.fetch(Request(url = "$origin/blocked", followRedirects = false))
    check(direct.status.code == 302 && direct.header("Location")?.endsWith("/forbidden") == true)
    val page = HttpFetcher.fetch(Request(url = "$origin/redirect"))
    check(page.baseUri == "$origin/quote" && page.body == "Grüße")
    check(page.status.code == 418 && page.header("x-trace") == "quote")
    check(page.cookies.single().value == "42")
    val cookie = HttpFetcher.fetch(Request(url = "$origin/send", cookies = mapOf("cart" to "42")))
    check(cookie.body == "cart=42")
    check(HttpFetcher.fetch(Request(url = "$origin/send")).body == "none")
    val failure = runCatching { HttpFetcher.fetch(Request(url = "$origin/loop")) }.exceptionOrNull()
    check(failure is SendCountExceedException || failure?.cause is SendCountExceedException)
    if (desktopNative) {
        expectFailure<IllegalArgumentException> { HttpFetcher.fetch(Request(url = "$origin/protocol")) }
        expectFailure<UnsupportedOperationException> {
            HttpFetcher.fetch(Request(url = "$origin/proxy").apply { proxy = origin })
        }
    }
}

private suspend fun checkRedirects(origin: String) {
    val result = HttpFetcher.fetch(Request(url = "$origin/chain/0"))
    check(result.body == "complete" && result.baseUri == "$origin/chain/5")
    if (desktopNative) {
        val credentialed = Request(
            url = "$origin/private",
            headers = mapOf("Authorization" to "Bearer fixture", "Proxy-Authorization" to "Basic dGVzdDp0ZXN0"),
            cookies = mapOf("cart" to "42"),
        )
        check(HttpFetcher.fetch(credentialed).body == "guest")
        expectFailure<SkrapeTimeoutException> {
            // Each hop takes 2.5 s. A fresh deadline per redirect would let both finish.
            HttpFetcher.fetch(Request(url = "$origin/deadline", timeout = 4.seconds))
        }
    }
}

private fun Request.post(address: String) {
    url = address
    method = Method.POST
    body = "data"
}

private suspend fun checkMutations(origin: String) {
    val rejected = HttpFetcher.fetch(Request(url = "$origin/rejected", method = Method.POST, body = "data"))
    check(rejected.status.code == 503)
    skrape {
        request { post("$origin/create") }
        check(response { status.code } == 201)
        check(response { body } == "created")
    }
    repeat(8) {
        skrape {
            request { post("$origin/fail") }
            val error = expectFailure<FetchException> { response { body } }
            check(error === expectFailure<FetchException> { response { status.code } })
        }
        check(HttpFetcher.fetch(Request(url = "$origin/healthy")).body == "ok")
    }
    skrape {
        request { post("$origin/cancel") }
        coroutineScope {
            val post = launch { response { body } }
            withTimeout(5_000) {
                while (HttpFetcher.fetch(Request(url = "$origin/started")).body != "yes") delay(10)
            }
            post.cancelAndJoin()
            check(post.isCancelled)
        }
        expectFailure<CancellationException> { response { status.code } }
    }
    expectFailure<SkrapeTimeoutException> {
        HttpFetcher.fetch(Request(url = "$origin/slow", timeout = 2.seconds))
    }
    expectFailure<FetchException> { HttpFetcher.fetch(Request(url = "$origin/truncated")) }
    check(HttpFetcher.fetch(Request(url = "$origin/healthy")).body == "ok")
}

private suspend fun checkInjectedFailures(origin: String, secure: String) {
    val pluginFailure = IllegalStateException("Injected plugin failed")
    val plugin = createClientPlugin("CallerPolicy") {
        onRequest { request, _ ->
            when (request.headers["X-Test"]) {
                "error" -> throw pluginFailure
                "cancel" -> throw CancellationException("Caller cancelled")
            }
        }
    }
    val client = HttpClient { install(plugin) }
    try {
        val fetcher = HttpFetcher.withClient(client)
        expectFailure<FetchException> { fetcher.fetch(Request(url = "$secure/untrusted")) }
        check(client.coroutineContext.job.isActive)
        check(fetcher.fetch(Request(url = "$origin/healthy")).body == "ok")
        val request = Request(url = "$origin/forbidden")
        val failure = expectFailure<IllegalStateException> {
            fetcher.fetch(request.copy(headers = mapOf("X-Test" to "error")))
        }
        check(failure === pluginFailure)
        expectFailure<CancellationException> {
            fetcher.fetch(request.copy(headers = mapOf("X-Test" to "cancel")))
        }
        checkLimits(origin, fetcher)
        check(client.coroutineContext.job.isActive)
        check(fetcher.fetch(Request(url = "$origin/healthy")).body == "ok")
    } finally {
        client.close()
        withTimeout(5_000) { client.coroutineContext.job.join() }
    }
}

private suspend fun checkTlsAndOwnership(origin: String, secure: String, certificates: String) {
    expectFailure<FetchException> { HttpFetcher.fetch(Request(url = "$secure/untrusted")) }
    val client = fixtureClient(certificates)
    try {
        val fetcher = HttpFetcher.withClient(client)
        check(fetcher.fetch(Request(url = "$secure/trusted")).body == "verified")
        check(fetcher.fetch(Request(url = "$origin/redirect")).status.code == 302)
        expectFailure<IllegalArgumentException> {
            fetcher.fetch(Request(url = "$origin/proxy").apply { proxy = origin })
        }
        check(client.coroutineContext.job.isActive)
    } finally {
        client.close()
        withTimeout(5_000) { client.coroutineContext.job.join() }
    }
}

private suspend fun checkLimits(origin: String, fetcher: Fetcher<Request>) {
    val boundary = 4 * 1024 * 1024
    check(fetcher.fetch(Request(url = "$origin/limit")).binaryBody?.size == boundary)
    if (desktopNative) {
        val error = expectFailure<FetchException> { fetcher.fetch(Request(url = "$origin/overflow")) }
        check(error.cause?.message == "Response exceeded $boundary bytes")
    } else {
        // Existing JVM consumers have no cap. The same bounded reader is tested in HttpFetcherContractTest.
        check(fetcher.fetch(Request(url = "$origin/overflow")).body.length == boundary + 1)
    }
}

private inline fun <reified T : Throwable> expectFailure(block: () -> Unit): T {
    val error = runCatching { block() }.exceptionOrNull()
    check(error is T) { "Expected ${T::class}, got $error" }
    return error
}
