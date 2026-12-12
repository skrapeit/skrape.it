package it.skrape.fetcher

import com.gargoylesoftware.htmlunit.*
import com.gargoylesoftware.htmlunit.html.HtmlPage
import com.gargoylesoftware.htmlunit.util.Cookie
import com.gargoylesoftware.htmlunit.util.NameValuePair
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import java.net.URL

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
        val httpResponse = page.webResponse

        Result(
            responseBody = if (page.isHtmlPage) (page as HtmlPage).asXml() else httpResponse.contentAsString,
            responseStatus = Result.Status(httpResponse.statusCode, httpResponse.statusMessage),
            contentType = httpResponse.contentType,
            headers = httpResponse.responseHeaders.toMap(),
            baseUri = page.url.toExternalForm(),
            cookies = httpResponse.responseHeaders
                .filter { it.name.equals("Set-Cookie", ignoreCase = true) }
                .mapNotNull { it.value.toCookie(page.url.host) }
        )
    }

    public fun render(html: String): String = WebClient(BrowserVersion.BEST_SUPPORTED).use { client ->
        client.loadHtmlCodeIntoCurrentWindow(html).asXml()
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
        @Suppress("MagicNumber") waitForBackgroundJavaScript(10_000)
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

public fun List<NameValuePair>.toMap(): Map<String, List<String>> =
    groupBy({ it.name.lowercase() }, { it.value })

internal fun Method.toHttpMethod(): HttpMethod = when (this) {
    Method.GET -> HttpMethod.GET
    Method.POST -> HttpMethod.POST
    Method.HEAD -> HttpMethod.HEAD
    Method.DELETE -> HttpMethod.DELETE
    Method.PATCH -> HttpMethod.PATCH
    Method.PUT -> HttpMethod.PUT
}
