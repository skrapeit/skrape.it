package it.skrape.browserpoc

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import it.skrape.browser.BrowserRequest
import it.skrape.browser.htmlDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.geckoview.GeckoRuntime
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.contains
import strikt.assertions.isEqualTo
import strikt.assertions.isNotNull
import strikt.assertions.isNull
import strikt.assertions.message
import kotlin.time.Duration.Companion.seconds

@RunWith(AndroidJUnit4::class)
class GeckoViewBackendTest {
    @Test
    fun renderAndInteract() = runBlocking<Unit> {
        val page = checkFormFixture(backend())
        val form = page.htmlDocument { findSingle("form") }
        expectThat(form.attribute("data-trusted-input")).isEqualTo("false")
        expectThat(form.attribute("data-trusted-click")).isEqualTo("false")
        expectThat(page.navigation).isNull()
    }

    @Test
    fun reportsScriptingPolicyFailure() {
        expectThrows<IllegalStateException> {
            backend().render(
                BrowserRequest(url = "http://127.0.0.1:38716/csp-page", timeout = 15.seconds).apply {
                    actions { javascript("document.title = 'changed'") }
                },
            )
        }.message.isNotNull().contains("blocked by CSP")
    }

    @Test
    fun reportsValuesThrownByJavaScript() {
        expectThrows<IllegalStateException> {
            backend().render(
                BrowserRequest(url = "http://127.0.0.1:38716/static", timeout = 15.seconds).apply {
                    actions { javascript("throw 'fixture script failed'") }
                },
            )
        }.message.isNotNull().contains("fixture script failed")
    }

    private suspend fun backend(): GeckoViewBackend {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val runtime = withContext(Dispatchers.Main) { GeckoRuntime.getDefault(context) }
        return GeckoViewBackend(runtime)
    }
}
