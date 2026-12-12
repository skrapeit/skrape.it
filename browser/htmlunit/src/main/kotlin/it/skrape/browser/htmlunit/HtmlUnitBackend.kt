package it.skrape.browser.htmlunit

import com.gargoylesoftware.htmlunit.BrowserVersion
import com.gargoylesoftware.htmlunit.HttpMethod
import com.gargoylesoftware.htmlunit.NicelyResynchronizingAjaxController
import com.gargoylesoftware.htmlunit.Page
import com.gargoylesoftware.htmlunit.WebClient
import com.gargoylesoftware.htmlunit.WebRequest
import com.gargoylesoftware.htmlunit.html.DomElement
import com.gargoylesoftware.htmlunit.html.HtmlElement
import com.gargoylesoftware.htmlunit.html.HtmlInput
import com.gargoylesoftware.htmlunit.html.HtmlPage
import com.gargoylesoftware.htmlunit.html.HtmlTextArea
import com.gargoylesoftware.htmlunit.util.Cookie
import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.BrowserStep
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.Key
import it.skrape.browser.Navigation
import it.skrape.browser.validate
import it.skrape.fetcher.Request
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import java.net.SocketTimeoutException
import java.net.URI

/**
 * Renders pages using a dedicated HtmlUnit session per request.
 *
 * [configureNavigation] sets HtmlUnit-specific navigation options such as headers or cookies.
 * The URL and timeout come from the browser request.
 */
public class HtmlUnitBackend(
    private val configureNavigation: Request.() -> Unit = {},
) : BrowserBackend {
    @Suppress("InjectDispatcher")
    override suspend fun render(request: BrowserRequest): BrowserSnapshot {
        request.validate()
        val timeoutMessage = "HtmlUnit request exceeded ${request.timeoutMillis} ms"
        return try {
            withTimeoutOrNull(request.timeoutMillis.toLong()) {
                runInterruptible(Dispatchers.IO) { renderPage(request) }
            } ?: throw BrowserTimeout(timeoutMessage)
        } catch (error: SocketTimeoutException) {
            throw BrowserTimeout(timeoutMessage, error)
        }
    }

    /** Renders supplied HTML in a fresh HtmlUnit session. */
    public fun renderHtml(html: String): String = WebClient(BrowserVersion.BEST_SUPPORTED).use { client ->
        client.loadHtmlCodeIntoCurrentWindow(html).asXml()
    }

    private fun renderPage(request: BrowserRequest): BrowserSnapshot {
        val navigation = Request(userAgent = BrowserVersion.BEST_SUPPORTED.userAgent)
            .apply(configureNavigation)
            .copy(url = request.url, timeout = request.timeoutMillis)
        return WebClient(BrowserVersion.BEST_SUPPORTED).use { client ->
            client.options.apply {
                timeout = navigation.timeout
                isRedirectEnabled = navigation.followRedirects
                isCssEnabled = false
                isDownloadImages = false
                isPopupBlockerEnabled = true
                isThrowExceptionOnScriptError = false
                isThrowExceptionOnFailingStatusCode = false
                isPrintContentOnFailingStatusCode = false
            }
            client.javaScriptTimeout = navigation.timeout.toLong()
            client.ajaxController = NicelyResynchronizingAjaxController()
            val url = URI(navigation.url).toURL()
            navigation.cookies.forEach { (name, value) ->
                client.cookieManager.addCookie(Cookie(url.host, name, value))
            }
            val initialRequest = WebRequest(url, HttpMethod.valueOf(navigation.method.name)).apply {
                setAdditionalHeader("User-Agent", navigation.userAgent)
                navigation.authentication?.let { setAdditionalHeader("Authorization", it.toHeaderValue()) }
                navigation.headers.forEach { (name, value) -> setAdditionalHeader(name, value) }
                navigation.body?.let { requestBody = it }
            }
            client.getPage<Page>(initialRequest)
            request.steps.forEach { step -> client.perform(step) }

            val page = client.currentWindow.enclosedPage
            val response = page.webResponse
            BrowserSnapshot(
                if (page is HtmlPage) page.asXml() else response.contentAsString,
                page.url.toExternalForm(),
                Navigation(
                    response.statusCode,
                    response.statusMessage,
                    response.responseHeaders.map { it.name to it.value },
                ),
            )
        }
    }

    private fun WebClient.perform(step: BrowserStep) {
        when (step) {
            is BrowserStep.WaitFor -> awaitElement(step.selector)
            is BrowserStep.Click -> awaitElement(step.selector).click<Page>()
            is BrowserStep.Fill -> {
                val element = awaitElement(step.selector)
                element.focus()
                when (element) {
                    is HtmlInput -> {
                        require(element.typeAttribute in textInputTypes) { "Expected a text field at ${step.selector}" }
                        element.valueAttribute = step.value
                    }
                    is HtmlTextArea -> element.text = step.value
                    else -> error("Expected a text field at ${step.selector}")
                }
                element.fireEvent("input")
            }
            is BrowserStep.Press -> {
                val page = currentWindow.enclosedPage as? HtmlPage
                val focused = page?.focusedElement as? HtmlElement
                    ?: error("No focused HTML element for ${step.key}")
                when (step.key) {
                    // HtmlUnit 2.63 handles implicit form submission through its character overload.
                    Key.Enter -> focused.type('\n')
                }
            }
            is BrowserStep.JavaScript -> {
                val page = currentWindow.enclosedPage as? HtmlPage ?: error("JavaScript requires an HTML page")
                options.isThrowExceptionOnScriptError = true
                try {
                    page.executeJavaScript("(function () {\n${step.source}\n})()")
                } finally {
                    options.isThrowExceptionOnScriptError = false
                }
            }
        }
    }

    private fun WebClient.awaitElement(selector: String): DomElement {
        while (true) {
            val page = currentWindow.enclosedPage as? HtmlPage
            page?.querySelector<DomElement>(selector)?.let { return it }
            Thread.sleep(SELECTOR_POLL_MILLIS)
        }
    }

    private companion object {
        const val SELECTOR_POLL_MILLIS = 25L
        val textInputTypes = setOf("text", "search", "email", "url", "tel", "password", "number")
    }
}
