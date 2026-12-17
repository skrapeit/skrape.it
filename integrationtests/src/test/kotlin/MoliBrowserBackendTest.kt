import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserStep
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.Key
import it.skrape.browser.extract
import it.skrape.browser.htmlDocument
import it.skrape.browser.moli.MoliBackend
import it.skrape.browser.moli.MoliFetchBackend
import it.skrape.browser.skrape
import it.skrape.test.ProxyFixture
import java.nio.file.Path
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.isA
import strikt.assertions.isEqualTo
import strikt.assertions.isFailure
import strikt.assertions.isTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@Tag("moli-runtime")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MoliBrowserBackendTest {
    private lateinit var backend: MoliBackend

    @BeforeAll
    fun prepare(@TempDir cache: Path) {
        backend = MoliBackend(cacheDirectory = cache)
        runBlocking {
            val executable = backend.prepare()
            expectThat(MoliFetchBackend(cacheDirectory = cache).prepare()).isEqualTo(executable)
        }
    }

    @Test
    fun rendersTheNativeBrowserFixtures() {
        NativeBrowserFixture().use { fixture ->
            runBlocking {
                MoliFetchBackend(backend.prepare()).checkProxyRouting()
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

    @Test
    fun waitsBeforeEvaluatingJavaScriptAndKeepsTheResponse(): Unit = NativeBrowserFixture().use { fixture ->
        runBlocking {
            skrape(backend) {
                request {
                    url = fixture.url + "/start"
                    actions {
                        waitFor("#ready")
                        javascript("""
                            await new Promise(resolve => setTimeout(resolve, 25));
                            document.querySelector('#ready').textContent = 'Grüße 🌍';
                        """)
                    }
                }
                expectThat(extract { findFirst("#ready").text }).isEqualTo("Grüße 🌍")
                response {
                    (val responseUrl, val status, val headers) = checkNotNull(navigation)
                    expectThat(responseUrl).isEqualTo(fixture.url + "/form")
                    expectThat(status).isEqualTo(200)
                    expectThat(headers.count { it.first.equals("Set-Cookie", true) }).isEqualTo(2)
                }
            }
            expectThat(fixture.formRequests.get()).isEqualTo(1)
        }
    }

    @Test
    fun scriptFailureDoesNotReplayNavigation(): Unit = NativeBrowserFixture().use { fixture ->
        val request = BrowserRequest(fixture.url + "/form").apply {
            actions { javascript("throw new Error('test failure')") }
        }
        expectThrows<BrowserFailure> { backend.render(request) }
        expectThat(fixture.formRequests.get()).isEqualTo(1)
    }

    @EnabledOnOs(OS.LINUX, OS.MAC)
    @Test
    fun keepsTheScriptContextAcrossAWait(): Unit = NativeBrowserFixture().use { fixture ->
        runBlocking {
            skrape(backend) {
                request {
                    url = fixture.url + "/form"
                    actions {
                        javascript("""
                            window.answer = 42;
                            setTimeout(() => document.body.appendChild(document.createElement('output')), 25);
                        """)
                        waitFor("output")
                        javascript("document.querySelector('output').textContent = String(window.answer)")
                    }
                }
                expectThat(extract { findFirst("output").text }).isEqualTo("42")
            }
            expectThat(fixture.formRequests.get()).isEqualTo(1)
        }
    }

    @EnabledOnOs(OS.LINUX, OS.MAC)
    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun sharesOnePageAcrossScriptAndFormActions(enter: Boolean): Unit = NativeBrowserFixture().use { fixture ->
        runBlocking {
            skrape(MoliBackend(executable = backend.prepare())) {
                request {
                    url = fixture.url + "/form"
                    timeout = 15.seconds
                    actions {
                        waitFor("#ready")
                        fill("input", "Kotlin")
                        javascript("""
                            await new Promise(resolve => setTimeout(resolve, 25));
                            document.querySelector('input').value += ' browser';
                        """)
                        if (enter) press(Key.Enter) else click("button")
                        waitFor("#result")
                    }
                }
                expectThat(extract { findFirst("#result").text }).isEqualTo("Kotlin browser")
                response { expectThat(url).isEqualTo(fixture.url + "/result?q=Kotlin+browser") }
            }
            expectThat(fixture.formRequests.get()).isEqualTo(1)
        }
    }

    @EnabledOnOs(OS.LINUX, OS.MAC)
    @Test
    fun usesTheProxyForInteractiveNavigation(): Unit = ProxyFixture().use { fixture ->
        val request = BrowserRequest(fixture.url + "/page", timeout = 15.seconds).apply {
            proxy = fixture.endpoint
            actions {
                waitFor("#ready")
                click("#next")
                waitFor("#result")
            }
        }
        val page = runBlocking { backend.render(request) }
        expectThat(page.url).isEqualTo(fixture.url + "/result")
        expectThat(fixture.proxyRequests.any { it.path == "/result" }).isTrue()
    }
}
