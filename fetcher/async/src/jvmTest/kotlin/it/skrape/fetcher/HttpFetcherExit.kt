package it.skrape.fetcher

import it.skrape.test.ProxyFixture
import strikt.api.expectThat
import strikt.assertions.isEqualTo

// A Gradle test worker exits explicitly. Only a standalone JVM observes lingering non-daemon threads.
suspend fun main() {
    ProxyFixture().use { site ->
        val direct = Request(url = "${site.directUrl}/redirect")
        val proxied = Request(url = "${site.url}/redirect").apply { proxy = site.endpoint }
        for (request in listOf(direct, proxied)) {
            expectThat(HttpFetcher.fetch(request).status.code).isEqualTo(200)
            expectThat(HttpFetcher.fetch(request.copy(followRedirects = false)).status.code).isEqualTo(302)
        }
    }
}
