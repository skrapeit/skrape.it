# HtmlUnit browser backend

Use the JVM artifact `it.skrape:skrapeit-browser-htmlunit` for a fresh HtmlUnit
`WebClient` per render. Set the proxy and site headers on the browser request.

```kotlin
import it.skrape.browser.htmlDocument
import it.skrape.browser.htmlunit.HtmlUnitBackend
import it.skrape.browser.skrapeBlocking

val title = skrapeBlocking(HtmlUnitBackend()) {
    request {
        url = "https://example.org"
        proxy = "http://localhost:8080"
        headers { "Accept-Language" to "de-DE" }
    }
    response { htmlDocument { titleText } }
}
```

The HTTP proxy applies to the document, redirects, loaded resources, JavaScript requests
and actions. For authentication, pass a [shared `proxyConfig`](../../docs/decisions/0003-request-proxies.md)
using `proxyConfig = gateway`. Use a trusted link to the gateway. HTTPS destinations use CONNECT
and keep certificate validation enabled. HtmlUnit rejects SOCKS5 and custom CONNECT headers.

The browser request's `headers` apply only to the initial scheme, host and effective port.
HtmlUnit scopes proxy credentials by host and port, so an authenticated proxy endpoint
cannot also serve as a page origin. Use `HtmlUnitBackend { ... }` for initial navigation
options such as cookies. A proxy or a `Proxy-*` header in that hook fails before navigation.
Inline `renderHtml` runs in its own session.
