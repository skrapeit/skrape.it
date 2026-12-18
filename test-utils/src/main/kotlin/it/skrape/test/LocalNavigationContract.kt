package it.skrape.test

import com.github.tomakehurst.wiremock.client.WireMock.*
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
public abstract class LocalNavigationContract(private val factory: LocalBrowserFactory) {
    @AutoClose
    private val wiremock = WireMockFixture()

    private val baseRequest by lazy { Request(url = wiremock.httpUrl, timeout = 15.seconds) }

    @Test
    public fun `can render from string`(): Unit = runBlocking<Unit> {
        val renderedHtml = factory().renderHtml(getMarkupFromFile("es6.html"))

        expectThat(renderedHtml.replace(Regex(">\\s+<"), "><"))
            .contains("<p><span>dynamically added</span></p>")
    }

    @Test
    public fun `fetches a local page with the default settings`(): Unit = runBlocking<Unit> {
        wiremock.setupStub()

        val fetched = render(baseRequest)

        expect {
            that(fetched.status { code }).isEqualTo(200)
            that(fetched.body).contains("i'm the title")
        }
    }

    @Test
    public fun `can fetch url and use HTTP verb GET by default`(): Unit = runBlocking<Unit> {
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
    public fun `will not throw exception on non existing url`(): Unit = runBlocking<Unit> {
        val request = baseRequest.copy(url = "${wiremock.httpUrl}/not-existing")

        val fetched = render(request)

        expectThat(fetched.status { code }).isEqualTo(404)
    }

    @Test
    public fun `will not follow redirects if configured`(): Unit = runBlocking<Unit> {
        wiremock.setupRedirect()
        val request = baseRequest.copy(followRedirects = false)

        val result = render(request)

        expectThat(result.status { code }).isEqualTo(302)
    }

    @Test
    public fun `will follow redirect by default`(): Unit = runBlocking<Unit> {
        wiremock.setupRedirect()

        val fetched = render(baseRequest)

        expectThat(fetched.baseUri).isEqualTo("${wiremock.httpUrl}/redirected")
        expectThat(fetched.status { code }).isEqualTo(404)
    }

    @Test
    public fun `can fetch cookies`(): Unit = runBlocking<Unit> {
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
    public fun `can handle HTTP verb POST`(): Unit = runBlocking<Unit> {
        wiremock.setupPostStub()
        val request = baseRequest.copy(method = Method.POST)

        val fetched = render(request)

        expectThat(fetched.body).contains("""{"data":"some value"}""")
        expectThat(fetched.contentType).isEqualTo("application/json; charset=UTF-8")
    }

    @Test
    public fun `can POST body`(): Unit = runBlocking {
        wiremock.client.register(
            post(urlEqualTo("/post"))
                .withRequestBody(equalToJson("""{"foo":"bar"}"""))
                .willReturn(okJson("""{"accepted":true}""")),
        )
        val request = baseRequest.copy(url = wiremock.httpUrl + "/post", method = Method.POST).apply {
            body { json { "foo" to "bar" } }
        }
        expectThat(render(request).body).isEqualTo("""{"accepted":true}""")
    }

    @Test
    public fun `can parse js rendered elements`(): Unit = runBlocking<Unit> {
        wiremock.setupStub(fileName = "js.html")

        val fetched = render(baseRequest)

        expectThat(fetched.body).contains("I have been dynamically added via Javascript")
    }

    @Test
    public fun `can parse js rendered elements from http page`(): Unit = runBlocking<Unit> {
        wiremock.setupStub(fileName = "js.html")
        val request = baseRequest.copy(
            url = wiremock.httpUrl,

        )

        val fetched = render(request)

        expectThat(fetched.body).contains("I have been dynamically added via Javascript")
    }

    @Test
    public fun `can parse es6 rendered elements from http page`(): Unit = runBlocking<Unit> {
        wiremock.setupStub(fileName = "es6.html")

        val fetched = render(baseRequest)
        expectThat(fetched.body).contains("dynamically added")
    }

    @Test
    public fun `will throw exception on timeout`(): Unit = runBlocking<Unit> {
        wiremock.setupStub(delay = 6000)

        expectThrows<BrowserTimeout> {
            render(baseRequest.copy(timeout = 1.seconds))
        }
    }

    private suspend fun render(request: Request): SkrapeResponse = factory {
        method = request.method
        followRedirects = request.followRedirects
        body = request.body
        headers = request.headers
    }.asFetcher().fetch(BrowserRequest(request.url, timeout = request.timeout))

    private fun getMarkupFromFile(file: String) = javaClass.getResource("/wiremock/__files/$file").readText()
}
