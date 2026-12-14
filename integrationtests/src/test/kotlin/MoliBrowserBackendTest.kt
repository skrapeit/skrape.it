import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserStep
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.htmlDocument
import it.skrape.browser.moli.MoliFetchBackend
import it.skrape.browser.skrape
import java.nio.file.Path
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

@Tag("moli-runtime")
class MoliBrowserBackendTest {
    @Test
    fun provisionsMoliAndRendersTheNativeBrowserFixtures(@TempDir cache: Path) {
        NativeBrowserFixture().use { fixture ->
            val backend = MoliFetchBackend(cacheDirectory = cache)
            runBlocking {
                val executable = backend.prepare()
                assertEquals(executable, MoliFetchBackend(cacheDirectory = cache).prepare())
                skrape(backend) {
                    request {
                        url = fixture.url + "/start"
                        actions { waitFor("#ready") }
                    }
                    response {
                        assertEquals(fixture.url + "/form", url)
                        assertEquals("ready", htmlDocument { findFirst("#ready").attribute("id") })
                        val meta = checkNotNull(navigation)
                        assertEquals(200, meta.status)
                        assertEquals(setOf("initial", "visit"), meta.cookiesFor(url).map { it.name }.toSet())
                    }
                }
                val resultUrl = fixture.url + "/result?q=Kotlin+browser"
                val navigation = checkNotNull(backend.render(BrowserRequest(resultUrl)).navigation)
                assertEquals(resultUrl, navigation.responseUrl)
                assertEquals(418, navigation.status)
                assertEquals(setOf("sent", "accepted"), navigation.cookiesFor(resultUrl).map { it.name }.toSet())
                assertEquals(2, navigation.headers.count { it.first.equals("Set-Cookie", ignoreCase = true) })

                val missing = BrowserRequest(fixture.url + "/form", listOf(BrowserStep.WaitFor("#missing")), 800)
                val error = runCatching { backend.render(missing) }.exceptionOrNull()
                assertInstanceOf(BrowserTimeout::class.java, error)
            }
        }
    }
}
