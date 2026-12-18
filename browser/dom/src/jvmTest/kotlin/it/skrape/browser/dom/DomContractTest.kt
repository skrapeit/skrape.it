package it.skrape.browser.dom

import it.skrape.test.*
import org.junit.jupiter.api.Tag

private val factory = LocalBrowserFactory { configure ->
    val backend = domBrowser(configureNavigation = configure)
    LocalBrowser(backend) { html -> backend.renderHtml(html) }
}

@Tag("dom-runtime")
class DomLocalNavigationTest : LocalNavigationContract(factory)

@Tag("dom-runtime")
class DomBrowserActionsTest : BrowserActionsContract(factory)

@Tag("dom-runtime")
class DomLocalProxyTest : LocalProxyContract(factory)
