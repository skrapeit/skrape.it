import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSupport
import it.skrape.browser.Key
import it.skrape.browser.cdp.CdpBackend
import it.skrape.browser.htmlDocument
import it.skrape.test.BrowserProxyContract
import java.nio.file.Path
import kotlin.time.Duration.Companion.seconds
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import org.junit.jupiter.api.parallel.Isolated
import strikt.api.expectThat
import strikt.assertions.isEqualTo
import strikt.assertions.isNull

@Tag("blood-browser-runtime")
@Isolated("Cancellation checks observe every child process of the test JVM")
@TestInstance(PER_CLASS)
class BloodBrowserBackendTest : BrowserProxyContract(blood()) {
    private val checks = NativeBrowserChecks(blood())

    @Test
    suspend fun exposesFinalResponseAfterRedirect() {
        expectThat(blood().capabilities().backend).isEqualTo("Blood Browser CDP")
        checks.checkFinalResponse(BrowserSupport.CONDITIONAL)
    }

    @Test
    suspend fun waitsForDelayedContentAndDropsTheOldResponseAfterPushState() {
        NativeBrowserFixture().use { fixture ->
            val request = BrowserRequest(fixture.url + "/start", timeout = 15.seconds).apply {
                actions {
                    waitFor("#ready")
                    javascript("""
                        document.querySelector('#ready').textContent = 'Loaded';
                        history.pushState(null, '', '/start');
                    """.trimIndent())
                }
            }
            val page = blood().render(request)
            expectThat(page.url).isEqualTo(fixture.url + "/start")
            expectThat(page.htmlDocument { findSingle("#ready").text }).isEqualTo("Loaded")
            expectThat(page.navigation).isNull()
        }
    }

    @Test
    suspend fun submitsByClick() {
        checks.checkForm { click("button") }
    }

    @Test
    suspend fun submitsByEnter() {
        checks.checkForm { press(Key.Enter) }
    }

    @Test
    suspend fun routesThroughAnUnauthenticatedProxy() {
        blood().checkProxyRouting()
    }

    @Test
    fun boundsAStalledJavaScriptAction() {
        checks.checkJavaScriptTimeout()
    }

    @Test
    suspend fun reapsBrowserProcessesOnCancellation() {
        checks.checkCancellation()
    }
}

private fun blood(): CdpBackend {
    val executable = System.getenv("SKRAPE_BLOOD")
    require(!executable.isNullOrBlank()) { "Set SKRAPE_BLOOD to the Blood Browser executable" }
    return CdpBackend.blood(Path.of(executable))
}
