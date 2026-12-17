package it.skrape.browser.htmlunit

import Testcontainer
import WireMockFixture
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.asFetcher
import it.skrape.fetcher.Cookie
import it.skrape.fetcher.Domain
import it.skrape.fetcher.Expires
import it.skrape.fetcher.Method
import it.skrape.fetcher.Request
import it.skrape.fetcher.SkrapeResponse
import it.skrape.fetcher.SameSite
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AutoClose
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.DisabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode
import setupCookiesStub
import setupPostStub
import setupRedirect
import setupStub
import strikt.api.expect
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.contains
import strikt.assertions.isEqualTo
import kotlin.time.Duration.Companion.seconds

@Execution(ExecutionMode.SAME_THREAD)
class HtmlUnitBackendTest {
    @AutoClose
    private val wiremock = WireMockFixture()

    private val baseRequest by lazy { Request(url = wiremock.httpUrl, timeout = 15.seconds) }

    @Test
    fun `can render from string`() = runBlocking<Unit> {
        val renderedHtml = HtmlUnitBackend().renderHtml(getMarkupFromFile("es6.html"))

        expectThat(renderedHtml.replace(Regex(">\\s+<"), "><"))
            .contains("<p><span>dynamically added</span></p>")
    }

    @Test
    fun `fetches a local page with the default settings`() = runBlocking<Unit> {
        wiremock.setupStub()

        val fetched = render(baseRequest)

        expect {
            that(fetched.status { code }).isEqualTo(200)
            that(fetched.body).contains("i'm the title")
        }
    }

    @Test
    fun `can fetch url and use HTTP verb GET by default`() = runBlocking<Unit> {
        wiremock.setupStub(path = "/example")

        val request = baseRequest.copy(
            url = "${wiremock.httpUrl}/example",

        )

        val fetched = render(request)

        expect {
            that(fetched.status { code }).isEqualTo(200)
            that(fetched.body).contains("i'm the title")
        }
    }

    @Test
    fun `will not throw exception on non existing url`() = runBlocking<Unit> {
        val request = baseRequest.copy(url = "${wiremock.httpUrl}/not-existing")

        val fetched = render(request)

        expectThat(fetched.status { code }).isEqualTo(404)
    }

    @Test
    fun `will not follow redirects if configured`() = runBlocking<Unit> {
        wiremock.setupRedirect()
        val request = baseRequest.copy(followRedirects = false)

        val result = render(request)

        expectThat(result.status { code }).isEqualTo(302)
    }

    @Test
    fun `will follow redirect by default`() = runBlocking<Unit> {
        wiremock.setupRedirect()

        val fetched = render(baseRequest)

        expectThat(fetched.baseUri).isEqualTo("${wiremock.httpUrl}/redirected")
        expectThat(fetched.status { code }).isEqualTo(404)
    }

    @Test
    fun `can fetch cookies`() = runBlocking<Unit> {
        wiremock.setupCookiesStub(path = "/cookies")

        val request = baseRequest.copy(
            url = "${wiremock.httpUrl}/cookies",

        )
        val fetched = render(request)

        expectThat(fetched.headerValues("Set-Cookie").size).isEqualTo(3)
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
                    httpOnly = true,
                ),
                Cookie(
                    "expireTest",
                    "value",
                    Expires.Date("Wed, 21 Oct 2015 07:28:00 GMT"),
                    2592000,
                    Domain("localhost", false),
                ),
            ),
        )
    }

    @Test
    fun `can handle HTTP verb POST`() = runBlocking<Unit> {
        wiremock.setupPostStub()
        val request = baseRequest.copy(method = Method.POST)

        val fetched = render(request)

        expectThat(fetched.body).contains("""{"data":"some value"}""")
        expectThat(fetched.contentType).isEqualTo("application/json; charset=UTF-8")
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    fun `can POST body`() = runBlocking<Unit> {
        val request = Request(
            url = "${Testcontainer.httpBin}/post",
            method = Method.POST,
        ).apply {
            body {
                json {
                    "foo" to "bar"
                }
            }
        }

        val fetched = render(request)
        expectThat(fetched.body).contains(""""data": "{\"foo\":\"bar\"}"""")
    }

    @Test
    fun `can parse js rendered elements`() = runBlocking<Unit> {
        wiremock.setupStub(fileName = "js.html")

        val fetched = render(baseRequest)

        expectThat(fetched.body).contains("I have been dynamically added via Javascript")
    }

    @Test
    fun `can parse js rendered elements from http page`() = runBlocking<Unit> {
        wiremock.setupStub(fileName = "js.html")
        val request = baseRequest.copy(
            url = wiremock.httpUrl,

        )

        val fetched = render(request)

        expectThat(fetched.body).contains("I have been dynamically added via Javascript")
    }

    @Test
    fun `can parse es6 rendered elements from http page`() = runBlocking<Unit> {
        wiremock.setupStub(fileName = "es6.html")

        val fetched = render(baseRequest)
        expectThat(fetched.body).contains("dynamically added")
    }

    @Test
    fun `will throw exception on timeout`() = runBlocking<Unit> {
        wiremock.setupStub(delay = 6000)

        expectThrows<BrowserTimeout> {
            render(baseRequest.copy(timeout = 1.seconds))
        }
    }

    private suspend fun render(request: Request): SkrapeResponse = HtmlUnitBackend {
        method = request.method
        followRedirects = request.followRedirects
        body = request.body
        headers = request.headers
    }.asFetcher().fetch(BrowserRequest(request.url, timeout = request.timeout))

    private fun getMarkupFromFile(file: String) = javaClass.getResource("/wiremock/__files/$file").readText()
}
