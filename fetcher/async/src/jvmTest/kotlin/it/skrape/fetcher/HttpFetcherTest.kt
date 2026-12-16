package it.skrape.fetcher

import Testcontainer
import WireMockFixture
import it.skrape.SkrapeTimeoutException
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AutoClose
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.DisabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode
import setupCookiesStub
import setupDeleteStub
import setupHeadStub
import setupPatchStub
import setupPostStub
import setupPutStub
import setupRedirect
import setupStub
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.contains
import strikt.assertions.isEqualTo
import kotlin.time.Duration.Companion.seconds

@Execution(ExecutionMode.SAME_THREAD)
class HttpFetcherTest {
    @AutoClose
    private val wiremock = WireMockFixture()

    private val baseRequest by lazy { Request(url = "${wiremock.httpUrl}/", timeout = 15.seconds) }

    @Test
    fun `can fetch http url and use HTTP verb GET by default`() {
        wiremock.setupStub(path = "/example")
        val request = baseRequest.copy(
            url = "${wiremock.httpUrl}/example",
        )

        val fetched = runBlocking { HttpFetcher.fetch(request) }

        expectThat(fetched.status { code }).isEqualTo(200)
        expectThat(fetched.contentType).isEqualTo("text/html;charset=UTF-8")
        expectThat(fetched.body).contains("i'm the title")

    }

    @Test
    fun `will not throw exception on non existing url`() {
        val request = baseRequest.copy(url = "${wiremock.httpUrl}/not-existing")

        val fetched = runBlocking { HttpFetcher.fetch(request) }

        expectThat(fetched.status { code }).isEqualTo(404)
    }

    @Test
    fun `will not follow redirects if configured`() {
        wiremock.setupRedirect()
        val request = baseRequest.copy(followRedirects = false)

        runBlocking {
            val fetched = HttpFetcher.fetch(request)

            expectThat(fetched.status { code }).isEqualTo(302)
        }

    }

    @Test
    fun `will follow redirect by default`() = runBlocking<Unit> {
        wiremock.setupRedirect()

        val fetched = HttpFetcher.fetch(baseRequest)

        expectThat(fetched.baseUri).isEqualTo("${wiremock.httpUrl}/redirected")
        expectThat(fetched.status.code).isEqualTo(404)
    }

    @Test
    fun `can fetch cookies`() {
        wiremock.setupCookiesStub(path = "/cookies")
        val request = baseRequest.copy(
            url = "${wiremock.httpUrl}/cookies",
        )
        val fetched = runBlocking { HttpFetcher.fetch(request) }

        expectThat(fetched.cookies).isEqualTo(
            listOf(
                Cookie("basic", "value", Expires.Session, null, Domain("localhost", false)),
                Cookie(
                    "advanced",
                    "advancedValue",
                    Expires.Session,
                    null,
                    Domain("localhost", true),
                    "/cookies",
                    SameSite.STRICT,
                    true,
                    httpOnly = true
                ),
                Cookie(
                    "expireTest",
                    "value",
                    Expires.Date("Wed, 21 Oct 2015 07:28:00 GMT"),
                    2592000,
                    Domain("localhost", false)
                )
            )
        )
    }

    @Test
    fun `can fetch url and use HTTP verb POST`() {
        wiremock.setupPostStub()
        val request = baseRequest.copy(method = Method.POST)

        val fetched = runBlocking { HttpFetcher.fetch(request) }

        expectThat(fetched.status { code }).isEqualTo(200)
        expectThat(fetched.contentType).isEqualTo("application/json;charset=UTF-8")
        expectThat(fetched.body).isEqualTo("""{"data":"some value"}""")
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    fun `can POST body`() {

        val request = Request(
            url = "${Testcontainer.httpBin}/post",
            method = Method.POST
        ).apply {
            body {
                json {
                    "foo" to "bar"
                }
            }
        }

        val fetched = runBlocking { HttpFetcher.fetch(request) }
        expectThat(fetched.body).contains(""""data": "{\"foo\":\"bar\"}"""")
    }

    @Test
    fun `can fetch url and use HTTP verb PUT`() {
        wiremock.setupPutStub()
        val request = baseRequest.copy(method = Method.PUT)

        val fetched = runBlocking { HttpFetcher.fetch(request) }

        expectThat(fetched.status { code }).isEqualTo(201)
        expectThat(fetched.body).isEqualTo("i'm a PUT stub")
    }

    @Test
    fun `can fetch url and use HTTP verb DELETE`() {
        wiremock.setupDeleteStub()
        val request = baseRequest.copy(method = Method.DELETE)

        val fetched = runBlocking { HttpFetcher.fetch(request) }

        expectThat(fetched.status { code }).isEqualTo(201)
        expectThat(fetched.body).isEqualTo("i'm a DELETE stub")
    }

    @Test
    fun `can fetch url and use HTTP verb PATCH`() {
        wiremock.setupPatchStub()
        val request = baseRequest.copy(method = Method.PATCH)

        val fetched = runBlocking { HttpFetcher.fetch(request) }

        expectThat(fetched.status { code }).isEqualTo(201)
        expectThat(fetched.body).isEqualTo("i'm a PATCH stub")
    }

    @Test
    fun `can fetch url and use HTTP verb HEAD`() {
        wiremock.setupHeadStub()
        val request = baseRequest.copy(method = Method.HEAD)

        val fetched = runBlocking { HttpFetcher.fetch(request) }

        expectThat(fetched.status { code }).isEqualTo(201)
        expectThat(fetched.header("result")).isEqualTo("i'm a HEAD stub")
    }

    @Test
    fun `will throw exception on timeout`() {
        wiremock.setupStub(path = "/delayed", delay = 6000)

        expectThrows<SkrapeTimeoutException> {
            HttpFetcher.fetch(Request(url = "${wiremock.httpUrl}/delayed"))
        }
    }
}
