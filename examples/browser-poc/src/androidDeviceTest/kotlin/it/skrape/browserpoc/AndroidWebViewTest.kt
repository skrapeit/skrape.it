package it.skrape.browserpoc

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import it.skrape.browser.webview.AndroidWebViewBackend
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertContains
import kotlin.test.assertEquals

@RunWith(AndroidJUnit4::class)
class AndroidWebViewTest {
    @Test
    fun renderAndInteract() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val page = checkFormFixture(AndroidWebViewBackend(context))
        assertContains(page.html, "data-trusted-input=\"false\"")
        assertContains(page.html, "data-trusted-click=\"false\"")
        assertEquals(418, page.navigation?.status)
    }

    @Test
    fun detachedWebViewSubmitsAFormAndReadsTheNextDocument() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        checkDetachedWebViewForm(AndroidWebViewBackend(context))
    }
}
