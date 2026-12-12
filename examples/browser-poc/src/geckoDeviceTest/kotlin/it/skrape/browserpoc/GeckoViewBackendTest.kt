package it.skrape.browserpoc

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import it.skrape.browser.BrowserRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.geckoview.GeckoRuntime
import kotlin.test.assertContains
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

@RunWith(AndroidJUnit4::class)
class GeckoViewBackendTest {
    @Test
    fun renderAndInteract() = runBlocking {
        val page = checkMobileFixture(backend())
        assertContains(page.html, "data-trusted-input=\"false\"")
        assertContains(page.html, "data-trusted-click=\"false\"")
        assertNull(page.navigation)
    }

    @Test
    fun reportsScriptingPolicyFailure() = runBlocking {
        val error = assertFailsWith<IllegalStateException> {
            backend().render(
                BrowserRequest(url = "http://127.0.0.1:38716/csp-page", timeoutMillis = 15_000).apply {
                    actions { javascript("document.title = 'changed'") }
                },
            )
        }
        assertContains(error.message.orEmpty(), "blocked by CSP")
    }

    @Test
    fun reportsValuesThrownByJavaScript() = runBlocking {
        val error = assertFailsWith<IllegalStateException> {
            backend().render(
                BrowserRequest(url = "http://127.0.0.1:38716/static", timeoutMillis = 15_000).apply {
                    actions { javascript("throw 'fixture script failed'") }
                },
            )
        }
        assertContains(error.message.orEmpty(), "fixture script failed")
    }

    private suspend fun backend(): GeckoViewBackend {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val runtime = withContext(Dispatchers.Main) { GeckoRuntime.getDefault(context) }
        return GeckoViewBackend(runtime)
    }
}
