package it.skrape.browserpoc

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import it.skrape.browser.webview.AndroidWebViewBackend
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import strikt.api.expectThat
import strikt.assertions.contains
import strikt.assertions.isEqualTo

@RunWith(AndroidJUnit4::class)
class AndroidWebViewTest {
    @Test
    fun rejectsPerRenderProxy() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        checkWebViewProxyRejection(AndroidWebViewBackend(context))
    }

    @Test
    fun renderAndInteract() = runBlocking<Unit> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val page = checkFormFixture(AndroidWebViewBackend(context))
        expectThat(page.html).contains("data-trusted-input=\"false\"")
        expectThat(page.html).contains("data-trusted-click=\"false\"")
        expectThat(page.navigation?.status).isEqualTo(418)
    }

    @Test
    fun detachedWebViewSubmitsAFormAndReadsTheNextDocument() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        checkDetachedWebViewForm(AndroidWebViewBackend(context))
    }
}
