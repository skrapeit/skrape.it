package it.skrape.browser.htmlunit

import it.skrape.test.*

private val htmlUnit = LocalBrowserFactory { configure ->
    val backend = HtmlUnitBackend(configure)
    LocalBrowser(backend, backend::renderHtml)
}

class HtmlUnitBackendTest : LocalNavigationContract(htmlUnit)

class BrowserActionsTest : BrowserActionsContract(htmlUnit)

class HtmlUnitProxyTest : LocalProxyContract(htmlUnit)
