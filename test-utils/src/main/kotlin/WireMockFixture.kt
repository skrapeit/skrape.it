import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options

/** One loopback server per test. Tests that only build requests never open a port. */
public class WireMockFixture : AutoCloseable {
    private val server = lazy {
        WireMockServer(
            options().bindAddress("127.0.0.1").dynamicPort().dynamicHttpsPort()
                .usingFilesUnderClasspath("wiremock"),
        ).apply { start() }
    }

    public val client: WireMock by lazy { WireMock("localhost", server.value.port()) }
    public val httpUrl: String get() = "http://localhost:${server.value.port()}"
    public val httpsUrl: String get() = "https://localhost:${server.value.httpsPort()}"

    override fun close() {
        if (server.isInitialized()) server.value.stop()
    }
}
