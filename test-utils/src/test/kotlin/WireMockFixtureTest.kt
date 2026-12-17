import com.github.tomakehurst.wiremock.client.WireMock
import io.restassured.RestAssured.given
import org.junit.jupiter.api.AutoClose
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode
import strikt.api.expectThat
import strikt.assertions.contains
import strikt.assertions.isEqualTo
import strikt.assertions.startsWith

@Execution(ExecutionMode.SAME_THREAD)
internal class WireMockFixtureTest {
    @AutoClose
    private val wiremock = WireMockFixture()

    @Test
    internal fun `wiremock returns corresponding urls`() {
        expectThat(wiremock) {
            get { httpUrl }.startsWith("http://localhost:")
            get { httpsUrl }.startsWith("https://localhost:")
        }
    }

    @Test
    internal fun `wiremock is running and admin page is available under http port`() {
        expectThat(callWiremock(path = "/__admin").statusCode()).isEqualTo(200)
    }

    @Test
    internal fun `wiremock is running and admin page is available under https port`() {
        expectThat(callWiremock(baseUri = wiremock.httpsUrl, path = "/__admin").statusCode()).isEqualTo(200)
    }

    @Test
    internal fun `can add file for stub`() {
        wiremock.setupStub(contentType = "text/html")
        with(callWiremock(path = "/")) {
            expectThat(statusCode()).isEqualTo(200)
            expectThat(contentType()).isEqualTo("text/html")
            expectThat(body().asString()).contains("<title>i'm the title</title>")
        }
    }

    @Test
    internal fun `can override stubs`() {
        wiremock.client.register(
            WireMock.get(WireMock.urlEqualTo("/abc"))
                .willReturn(
                    WireMock.aResponse()
                        .withStatus(418),
                ),
        )
        expectThat(callWiremock(path = "/abc").statusCode()).isEqualTo(418)

        wiremock.client.register(
            WireMock.get(WireMock.urlEqualTo("/abc"))
                .willReturn(
                    WireMock.aResponse()
                        .withStatus(201),
                ),
        )
        expectThat(callWiremock(path = "/abc").statusCode()).isEqualTo(201)
    }

    @Test
    internal fun `can override convenient stubs`() {
        wiremock.setupStub(path = "/xyz", statusCode = 418)
        expectThat(callWiremock(path = "/xyz").statusCode()).isEqualTo(418)

        wiremock.setupStub(path = "/abc", statusCode = 201)
        expectThat(callWiremock(path = "/abc").statusCode()).isEqualTo(201)
    }

    @Suppress("ExplicitCollectionElementAccessMethod")
    private fun callWiremock(baseUri: String = wiremock.httpUrl, path: String) =
        given().baseUri(baseUri).relaxedHTTPSValidation()
            .`when`().get(path)
            .then()
            .extract()
}
