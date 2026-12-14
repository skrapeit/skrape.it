package it.skrape.browser.htmlunit

import it.skrape.browser.BrowserAction
import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserCapabilities
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.BrowserStep
import it.skrape.browser.BrowserSupport
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.Key
import it.skrape.browser.Navigation
import it.skrape.browser.NavigationCapabilities
import it.skrape.browser.validate
import it.skrape.fetcher.Request
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import org.htmlunit.BrowserVersion
import org.htmlunit.HttpMethod
import org.htmlunit.NicelyResynchronizingAjaxController
import org.htmlunit.Page
import org.htmlunit.ScriptException
import org.htmlunit.StringWebResponse
import org.htmlunit.WebClient
import org.htmlunit.WebRequest
import org.htmlunit.WebResponse
import org.htmlunit.html.DomElement
import org.htmlunit.html.HtmlElement
import org.htmlunit.html.HtmlInput
import org.htmlunit.html.HtmlPage
import org.htmlunit.html.HtmlTextArea
import org.htmlunit.http.Cookie
import org.htmlunit.util.WebConnectionWrapper
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URI
import java.util.Collections
import java.util.WeakHashMap
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource
import it.skrape.fetcher.requestTimeoutMillis

/**
 * Renders pages using a dedicated HtmlUnit session per request.
 *
 * [configureNavigation] sets HtmlUnit-specific navigation options such as headers or cookies.
 * The URL and timeout come from the browser request.
 */
public class HtmlUnitBackend(
    private val configureNavigation: Request.() -> Unit = {},
) : BrowserBackend {
    override fun capabilities(steps: List<BrowserStep>): BrowserCapabilities = BrowserCapabilities(
        backend = "HtmlUnit",
        actions = BrowserAction.entries.toSet(),
        navigation = NavigationCapabilities(BrowserSupport.CONDITIONAL),
    )

    override suspend fun render(request: BrowserRequest): BrowserSnapshot {
        request.validate()
        val navigation = Request(userAgent = BrowserVersion.BEST_SUPPORTED.userAgent)
            .apply(configureNavigation)
            .copy(url = request.url, timeout = request.timeout)
        return withTimeoutOrNull(request.timeout) {
            renderPage(request, navigation)
        } ?: throw BrowserTimeout("HtmlUnit request exceeded ${request.timeout}")
    }

    /** Renders supplied HTML in a fresh session and waits up to five seconds for background scripts. */
    public fun renderHtml(html: String): String = WebClient(BrowserVersion.BEST_SUPPORTED).use { client ->
        val url = URI(INLINE_HTML_URL).toURL()
        client.webConnection = object : WebConnectionWrapper(client.webConnection) {
            override fun getResponse(request: WebRequest): WebResponse =
                if (request.url.toExternalForm() == INLINE_HTML_URL) StringWebResponse(html, url)
                else super.getResponse(request)
        }
        // Full navigation starts the JavaScript event loop for the supplied document.
        val page = client.getPage<HtmlPage>(url)
        client.awaitBackgroundScripts(INLINE_SCRIPT_WAIT_MILLIS)
        page.asXml()
    }

    @Suppress("InjectDispatcher")
    private suspend fun renderPage(request: BrowserRequest, navigation: Request): BrowserSnapshot =
        try {
            runInterruptible(Dispatchers.IO) { loadPage(request, navigation) }
        } catch (error: IOException) {
            currentCoroutineContext().ensureActive()
            throw when (error) {
                is SocketTimeoutException -> BrowserTimeout("HtmlUnit request exceeded ${request.timeout}", error)
                else -> BrowserFailure("HtmlUnit navigation failed", error)
            }
        } catch (error: ScriptException) {
            currentCoroutineContext().ensureActive()
            throw BrowserFailure("HtmlUnit script failed: ${error.message}", error)
        }

    private fun loadPage(request: BrowserRequest, navigation: Request): BrowserSnapshot =
        WebClient(BrowserVersion.BEST_SUPPORTED).use { client ->
            client.options.apply {
                timeout = requestTimeoutMillis(navigation.timeout)
                isRedirectEnabled = navigation.followRedirects
                isCssEnabled = false
                isDownloadImages = false
                isPopupBlockerEnabled = true
                isThrowExceptionOnScriptError = false
                isThrowExceptionOnFailingStatusCode = false
                isPrintContentOnFailingStatusCode = false
            }
            client.javaScriptTimeout = navigation.timeout.inWholeMilliseconds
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
            // HtmlUnit mutates the WebRequest URL on pushState and replaceState.
            val origins = Collections.synchronizedMap(WeakHashMap<WebResponse, String>())
            client.webConnection = object : WebConnectionWrapper(client.webConnection) {
                override fun getResponse(request: WebRequest): WebResponse =
                    super.getResponse(request).also { origins[it] = request.url.toExternalForm() }
            }
            val initialPage = client.getPage<Page>(initialRequest)
            if (request.steps.isEmpty() && initialPage is HtmlPage) {
                client.awaitBackgroundScripts(request.timeout.inWholeMilliseconds)
            }
            request.steps.forEach { step -> client.perform(step) }

            val page = client.currentWindow.enclosedPage
            val response = page.webResponse
            val finalUrl = page.url.toExternalForm()
            val origin = origins[response]?.takeIf { it.substringBefore('#') == finalUrl.substringBefore('#') }
            BrowserSnapshot(
                if (page is HtmlPage) page.asXml() else response.contentAsString,
                finalUrl,
                origin?.let { responseUrl ->
                    Navigation(
                        response.statusCode,
                        response.statusMessage,
                        response.responseHeaders.map { it.name to it.value },
                        responseUrl = responseUrl,
                    )
                },
            )
        }

    private fun WebClient.perform(step: BrowserStep) {
        when (step) {
            is BrowserStep.WaitFor -> awaitElement(step.selector)
            is BrowserStep.Click -> awaitElement(step.selector).click()
            is BrowserStep.Fill -> fill(step)
            is BrowserStep.Press -> {
                val page = currentWindow.enclosedPage as? HtmlPage
                val focused = page?.focusedElement as? HtmlElement
                    ?: throw BrowserFailure("No focused HTML element for ${step.key}")
                when (step.key) {
                    Key.Enter -> focused.type('\n')
                }
            }
            is BrowserStep.JavaScript -> {
                val page = currentWindow.enclosedPage as? HtmlPage
                    ?: throw BrowserFailure("JavaScript requires an HTML page")
                options.isThrowExceptionOnScriptError = true
                try {
                    page.executeJavaScript("(function () {\n${step.source}\n})()")
                } finally {
                    options.isThrowExceptionOnScriptError = false
                }
            }
        }
    }

    private fun WebClient.fill(step: BrowserStep.Fill) {
        val element = awaitElement(step.selector)
        element.focus()
        when {
            element is HtmlInput && element.typeAttribute in textInputTypes -> element.value = step.value
            element is HtmlTextArea -> element.text = step.value
            else -> throw BrowserFailure("Expected a text field at ${step.selector}")
        }
        element.fireEvent("input")
    }

    private fun WebClient.awaitElement(selector: String): DomElement {
        while (true) {
            val page = currentWindow.enclosedPage as? HtmlPage
            page?.querySelector<DomElement>(selector)?.let { return it }
            Thread.sleep(POLL_MILLIS)
        }
    }

    private fun WebClient.awaitBackgroundScripts(timeoutMillis: Long) {
        val deadline = TimeSource.Monotonic.markNow() + timeoutMillis.milliseconds
        // Poll with an interruptible wait so render cancellation can close the session promptly.
        while (deadline.hasNotPassedNow() && webWindows.any { it.jobManager.jobCount > 0 }) {
            Thread.sleep(POLL_MILLIS)
        }
    }

    private companion object {
        const val POLL_MILLIS = 25L
        const val INLINE_SCRIPT_WAIT_MILLIS = 5_000L
        const val INLINE_HTML_URL = "https://www.htmlunit.org/dummy.html"
        val textInputTypes = setOf("text", "search", "email", "url", "tel", "password", "number")
    }
}
