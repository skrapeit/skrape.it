package it.skrape.browserpoc

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import it.skrape.browser.webview.AndroidWebViewBackend
import it.skrape.browser.htmlDocument
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import strikt.api.expectThat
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
        val form = page.htmlDocument { findSingle("form") }
        expectThat(form.attribute("data-trusted-input")).isEqualTo("false")
        expectThat(form.attribute("data-trusted-click")).isEqualTo("false")
        expectThat(page.navigation?.status).isEqualTo(418)
    }

    @Test
    fun detachedWebViewSubmitsAFormAndReadsTheNextDocument() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        checkDetachedWebViewForm(AndroidWebViewBackend(context))
    }
}
