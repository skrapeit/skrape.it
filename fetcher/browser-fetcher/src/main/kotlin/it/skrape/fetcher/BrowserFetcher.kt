package it.skrape.fetcher

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import org.htmlunit.BrowserVersion
import org.htmlunit.HttpMethod
import org.htmlunit.NicelyResynchronizingAjaxController
import org.htmlunit.Page
import org.htmlunit.SilentCssErrorHandler
import org.htmlunit.StringWebResponse
import org.htmlunit.WebClient
import org.htmlunit.WebRequest
import org.htmlunit.WebResponse
import org.htmlunit.html.HtmlPage
import org.htmlunit.http.Cookie
import org.htmlunit.util.NameValuePair
import org.htmlunit.util.WebConnectionWrapper
import java.net.URL

private const val INLINE_SCRIPT_WAIT_MILLIS = 5_000L
private const val INLINE_HTML_URL = "https://www.htmlunit.org/dummy.html"

public object BrowserFetcher : NonBlockingFetcher<Request> {
    override val requestBuilder: Request get() = Request()

    @Suppress("InjectDispatcher")
    override suspend fun fetch(request: Request): Result = runInterruptible(Dispatchers.IO) { fetchPage(request) }

    private fun fetchPage(request: Request): Result = WebClient(BrowserVersion.BEST_SUPPORTED).use { client ->
        client.withOptions(request)
        val webRequest = WebRequest(URL(request.url), request.method.toHttpMethod()).apply {
            request.body?.let { requestBody = it }
        }
        val page: Page = client.getPage(client.currentWindow.topWindow, webRequest)
        if (page is HtmlPage) {
            client.waitForBackgroundJavaScript(request.timeout.toLong())
        }
        val httpResponse = page.webResponse

        Result(
            responseBody = if (page is HtmlPage) page.asXml() else httpResponse.contentAsString,
            responseStatus = Result.Status(httpResponse.statusCode, httpResponse.statusMessage),
            contentType = httpResponse.contentType,
            headers = httpResponse.responseHeaders.toResponseHeaders(),
            baseUri = page.url.toExternalForm(),
            cookies = httpResponse.responseHeaders
                .filter { it.name.equals("Set-Cookie", ignoreCase = true) }
                .mapNotNull { it.value.toCookie(page.url.host) }
        )
    }

    public fun render(html: String): String = WebClient(BrowserVersion.BEST_SUPPORTED).use { client ->
        // Use the full page lifecycle so the JavaScript event loop starts for inline HTML.
        val url = URL(INLINE_HTML_URL)
        client.webConnection = object : WebConnectionWrapper(client.webConnection) {
            override fun getResponse(request: WebRequest): WebResponse =
                if (request.url.toExternalForm() == INLINE_HTML_URL) StringWebResponse(html, url)
                else super.getResponse(request)
        }
        val page = client.getPage<HtmlPage>(url)
        client.waitForBackgroundJavaScript(INLINE_SCRIPT_WAIT_MILLIS)
        page.asXml()
    }

    private fun WebClient.withOptions(request: Request) = apply {
        cssErrorHandler = SilentCssErrorHandler()
        ajaxController = NicelyResynchronizingAjaxController()
        createCookies(request)
        addRequestHeader("User-Agent", request.userAgent)
        request.authentication?.let { addRequestHeader("Authorization", it.toHeaderValue()) }
        request.headers.forEach {
            addRequestHeader(it.key, it.value)
        }
        options.apply {
            timeout = request.timeout
            isRedirectEnabled = request.followRedirects
            maxInMemory = 0
            isCssEnabled = false
            isPopupBlockerEnabled = true
            isDownloadImages = false
            isThrowExceptionOnScriptError = false
            isThrowExceptionOnFailingStatusCode = false
            isPrintContentOnFailingStatusCode = false
            historySizeLimit = 0
            historyPageCacheLimit = 0
        }
    }

    private fun WebClient.createCookies(request: Request) {
        val domain = URL(request.url).host
        request.cookies.forEach { (name, value) -> cookieManager.addCookie(Cookie(domain, name, value)) }
    }

}

public fun Map<String, String>.asRawCookieSyntax(): String =
        entries.joinToString(";", postfix = ";") { "${it.key}=${it.value}" }

internal fun List<NameValuePair>.toResponseHeaders(): Map<String, List<String>> =
    groupBy({ it.name.lowercase() }, { it.value })

internal fun Method.toHttpMethod(): HttpMethod = when (this) {
    Method.GET -> HttpMethod.GET
    Method.POST -> HttpMethod.POST
    Method.HEAD -> HttpMethod.HEAD
    Method.DELETE -> HttpMethod.DELETE
    Method.PATCH -> HttpMethod.PATCH
    Method.PUT -> HttpMethod.PUT
}
