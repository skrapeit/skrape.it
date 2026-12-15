import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserStep
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.htmlDocument
import it.skrape.browser.moli.MoliFetchBackend
import it.skrape.browser.skrape
import java.nio.file.Path
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import strikt.api.expectThat
import strikt.assertions.isA
import strikt.assertions.isEqualTo
import strikt.assertions.isFailure
import kotlin.time.Duration.Companion.milliseconds

@Tag("moli-runtime")
class MoliBrowserBackendTest {
    @Test
    fun provisionsMoliAndRendersTheNativeBrowserFixtures(@TempDir cache: Path) {
        NativeBrowserFixture().use { fixture ->
            val backend = MoliFetchBackend(cacheDirectory = cache)
            runBlocking {
                val executable = backend.prepare()
                expectThat(MoliFetchBackend(cacheDirectory = cache).prepare()).isEqualTo(executable)
                MoliFetchBackend(executable).checkProxyRouting()
                skrape(backend) {
                    request {
                        url = fixture.url + "/start"
                        actions { waitFor("#ready") }
                    }
                    response {
                        expectThat(url).isEqualTo(fixture.url + "/form")
                        expectThat(htmlDocument { findFirst("#ready").attribute("id") }).isEqualTo("ready")
                        val meta = checkNotNull(navigation)
                        expectThat(meta.status).isEqualTo(200)
                        expectThat(meta.cookiesFor(url).map { it.name }.toSet()).isEqualTo(setOf("initial", "visit"))
                    }
                }
                val resultUrl = fixture.url + "/result?q=Kotlin+browser"
                val navigation = checkNotNull(backend.render(BrowserRequest(resultUrl)).navigation)
                expectThat(navigation.responseUrl).isEqualTo(resultUrl)
                expectThat(navigation.status).isEqualTo(418)
                expectThat(navigation.cookiesFor(resultUrl).map { it.name }.toSet())
                    .isEqualTo(setOf("sent", "accepted"))
                expectThat(navigation.headers.count { it.first.equals("Set-Cookie", ignoreCase = true) }).isEqualTo(2)

                val missing = BrowserRequest(
                    fixture.url + "/form",
                    listOf(BrowserStep.WaitFor("#missing")),
                    timeout = 800.milliseconds,
                )
                val result = runCatching { backend.render(missing) }
                expectThat(result).isFailure().isA<BrowserTimeout>()
            }
        }
    }
}
