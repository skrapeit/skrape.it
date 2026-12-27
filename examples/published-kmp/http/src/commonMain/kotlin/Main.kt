package it.skrape.consumer

import io.ktor.client.HttpClient
import io.ktor.client.plugins.SendCountExceedException
import it.skrape.SkrapeTimeoutException
import it.skrape.fetcher.*
import kotlinx.coroutines.*
import kotlin.time.Duration.Companion.milliseconds

internal expect fun fixtureClient(certificates: String): HttpClient
internal expect val desktopNative: Boolean

/** A consumer of the staged coordinates. The loopback server checks connections and request counts. */
fun main(args: Array<String>) = runBlocking {
    val (origin, secure, certificates) = args
    checkResponses(origin)
    checkMutations(origin)
    checkTlsAndOwnership(origin, secure, certificates)
    checkLimits(origin)
    println("HTTP consumer passed")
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
        HttpFetcher.fetch(Request(url = "$origin/slow", timeout = 500.milliseconds))
    }
    expectFailure<FetchException> { HttpFetcher.fetch(Request(url = "$origin/truncated")) }
    check(HttpFetcher.fetch(Request(url = "$origin/healthy")).body == "ok")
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

private suspend fun checkLimits(origin: String) {
    val boundary = 4 * 1024 * 1024
    check(HttpFetcher.fetch(Request(url = "$origin/limit")).binaryBody?.size == boundary)
    if (desktopNative) {
        val error = expectFailure<FetchException> { HttpFetcher.fetch(Request(url = "$origin/overflow")) }
        check(error.cause?.message == "Response exceeded $boundary bytes")
    } else {
        // Existing JVM consumers have no cap. The same bounded reader is tested in HttpFetcherContractTest.
        check(HttpFetcher.fetch(Request(url = "$origin/overflow")).body.length == boundary + 1)
    }
}

private inline fun <reified T : Throwable> expectFailure(block: () -> Unit): T {
    val error = runCatching { block() }.exceptionOrNull()
    check(error is T) { "Expected ${T::class}, got $error" }
    return error
}
