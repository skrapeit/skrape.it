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
import it.skrape.core.htmlDocument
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
public open class LocalNavigationContract(private val factory: LocalBrowserFactory) {
    @AutoClose
    private val wiremock = WireMockFixture()

    private val baseRequest by lazy { Request(url = wiremock.httpUrl, timeout = 15.seconds) }

    @Test
    public suspend fun canRenderFromString(): Unit {
        val renderedHtml = factory().renderHtml(getMarkupFromFile("es6.html"))

        assertUpdatedParagraphs(renderedHtml)
    }

    @Test
    public suspend fun fetchesALocalPageWithTheDefaultSettings(): Unit {
        wiremock.setupStub()

        val fetched = render(baseRequest)

        expect {
            that(fetched.status { code }).isEqualTo(200)
            that(htmlDocument(fetched.body).titleText).isEqualTo("i'm the title")
        }
    }

    @Test
    public suspend fun canFetchUrlAndUseHttpVerbGETByDefault(): Unit {
        wiremock.setupStub(path = "/example")

        val request = baseRequest.copy(url = "${wiremock.httpUrl}/example")

        val fetched = render(request)

        expect {
            that(fetched.status { code }).isEqualTo(200)
            that(htmlDocument(fetched.body).titleText).isEqualTo("i'm the title")
        }
    }

    @Test
    public suspend fun willNotThrowExceptionOnNonExistingUrl(): Unit {
        val request = baseRequest.copy(url = "${wiremock.httpUrl}/not-existing")

        val fetched = render(request)

        expectThat(fetched.status { code }).isEqualTo(404)
    }

    @Test
    public suspend fun willNotFollowRedirectsIfConfigured(): Unit {
        wiremock.setupRedirect()
        val request = baseRequest.copy(followRedirects = false)

        val result = render(request)

        expectThat(result.status { code }).isEqualTo(302)
    }

    @Test
    public suspend fun willFollowRedirectByDefault(): Unit {
        wiremock.setupRedirect()

        val fetched = render(baseRequest)

        expectThat(fetched.baseUri).isEqualTo("${wiremock.httpUrl}/redirected")
        expectThat(fetched.status { code }).isEqualTo(404)
    }

    @Test
    public suspend fun canFetchCookies(): Unit {
        wiremock.setupCookiesStub(path = "/cookies")

        val request = baseRequest.copy(url = "${wiremock.httpUrl}/cookies")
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
    public suspend fun canHandleHttpVerbPOST(): Unit {
        wiremock.setupPostStub()
        val request = baseRequest.copy(method = Method.POST)

        val fetched = render(request)

        expectThat(fetched.body).contains("""{"data":"some value"}""")
        expectThat(fetched.contentType).isEqualTo("application/json; charset=UTF-8")
    }

    @Test
    public suspend fun canPostBody(): Unit {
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
    public suspend fun canParseJsRenderedElementsFromInlineHtml(): Unit {
        val html = factory().renderHtml(getMarkupFromFile("js.html"))
        assertNewElement(html)
    }

    @Test
    public suspend fun canParseJsRenderedElementsFromHttpPage(): Unit {
        wiremock.setupStub(fileName = "js.html")
        assertNewElement(render(baseRequest).body)
    }

    @Test
    public suspend fun canParseEs6RenderedElementsFromHttpPage(): Unit {
        wiremock.setupStub(fileName = "es6.html")

        val fetched = render(baseRequest)
        assertUpdatedParagraphs(fetched.body)
    }

    private fun assertUpdatedParagraphs(html: String) {
        val spans = htmlDocument(html).findAll("body > p > span:only-child")
        expectThat(spans.map { it.text }).isEqualTo(listOf("dynamically added", "dynamically added"))
    }

    private fun assertNewElement(html: String) {
        val added = htmlDocument(html).findSingle("body > div.dynamic")
        expectThat(added.text).isEqualTo("I have been dynamically added via Javascript")
    }

    @Test
    public fun willThrowExceptionOnTimeout(): Unit {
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

    private fun getMarkupFromFile(file: String) =
        requireNotNull(javaClass.getResource("/wiremock/__files/$file")).readText()
}
