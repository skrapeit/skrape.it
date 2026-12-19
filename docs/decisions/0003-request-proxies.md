# Per-request proxies for HTTP and browser rendering

**Implemented in the 2.0 development branch** · [Implementation tracker #334](https://github.com/skrapeit/skrape.it/issues/334)

Use the same proxy configuration for a plain HTTP fetch and a complete browser render.
Support a local forward proxy, an IP-authorized gateway and a gateway with a username and
password. The application supplies the connection details. The provider controls its exit IPs.

Import `it.skrape.fetcher.proxyConfig` for the reusable builder. The shortcut and
inline builder are members of both request types. Check the [support matrix](#backend-support)
before choosing an engine. The same settings work in suspending and blocking calls.

## Select a proxy

For a local proxy, set the endpoint on the request. The destination can use HTTPS even
when the connection to the proxy uses HTTP.

```kotlin
skrape {
    request {
        url = "https://example.org"
        proxy = "http://localhost:8080"
    }
    response { status.code }
}
```

For a gateway with credentials, supply the fields separately. This avoids embedding
secrets in a URL and preserves characters such as `@`, `:` and `%` in passwords.

```kotlin
request {
    url = productUrl
    proxy {
        host = proxyHost
        port = proxyPort
        username = proxyUser
        password = proxyPassword
    }
}
```

For multiple calls, build an immutable configuration once. In this example the HTTP call
reads the status and the browser waits for products loaded by JavaScript. They are two
independent executions. The same browser example also works with `HtmlUnitBackend()` when
the page and selected proxy options are supported.

```kotlin
val gateway = proxyConfig {
    host = proxyHost
    port = proxyPort
    username = proxyUser
    password = proxyPassword
}

val status = skrape {
    request {
        url = productUrl
        proxyConfig = gateway
    }
    response { status.code }
}

val title = skrape(PlaywrightBackend()) {
    request {
        url = productUrl
        proxyConfig = gateway
        timeout = 30.seconds
        actions {
            click("#load-more")
            waitFor(".next-page")
        }
    }
    response { htmlDocument { titleText } }
}
```

### Map dashboard settings to the DSL

Select an HTTP proxy connection in the provider dashboard. Use the actual host, integer
port and complete credentials for the chosen product. These example endpoints come from
the providers' documentation and can vary by account or location.

| Connection | Example endpoint | What to supply |
| --- | --- | --- |
| Local or IP-authorized | `localhost:8080` | Use the shorthand with an explicit scheme. Omit both credential fields. |
| [Byteful residential](https://documentation.byteful.com/general/generating-residential-proxies) | `residential.byteful.com:8765` | Preserve the generated username, including any location, session ID and lifetime suffixes. Use the proxy password. |
| [MangoProxy](https://mangoproxy.com/dev/) | `p2.mangoproxy.com:2334` | Choose location and session settings in the [generator](https://help.mangoproxy.com/en/getting-started/setup-proxy/). Copy the full generated login and password. |

Keep credentials in application secret storage. A provider can rotate addresses even
within one render. For a multi-step flow, choose the provider's sticky session option
if available. Reusing `gateway` shares connection settings only. Browser cookies, storage
and a fixed exit IP have separate lifetimes. Vendor builders, account management, scraping
API endpoints and automatic rotation or failover are outside this design.

## Request contract

Keep the model and builder in `fetcher/base`, which both HTTP and browser modules already
use. [Request](../../fetcher/base/src/commonMain/kotlin/it/skrape/fetcher/Request.kt) and
[BrowserRequest](../../browser/src/commonMain/kotlin/it/skrape/browser/BrowserBackend.kt)
share the DSL. Platform adapters translate it to engine settings.

- Store one optional `ProxyConfig` per request. The string shorthand, inline builder and
  `proxyConfig = gateway` replace the whole value. A new endpoint cannot inherit old credentials.
  `proxy = null` clears the selection. Preserve the configuration across `copy()` and
  snapshot mutable inputs before execution.
- The inline builder defaults to HTTP. Validate a nonempty host, a port in `1..65535`
  and either both credential fields or neither. Parse bracketed IPv6 endpoints. Require an
  explicit scheme and port in the shorthand. Reject user info, paths other than `/`,
  queries, fragments and unsupported schemes without printing the input.
- Without a selection, keep the current transport behavior. A caller-owned client keeps
  control of its own proxy. Reject an override on `HttpFetcher.withClient` before I/O.
- Preserve request deadlines, cancellation and redirect policy. An HTTP execution keeps
  its route through redirects. Reading another projection of its stored outcome sends no
  extra request. An explicit `scrape()` uses the selected route again.
- Each browser render uses one configuration for its document, redirects, loaded
  resources, frames, JavaScript requests and action-driven navigations. Every render
  starts independently, including repeated browser `response` calls. Browser installation,
  unrelated process traffic and the connection to a remote renderer are separate.

### Transport, credentials and headers

| Exchange | Behavior |
| --- | --- |
| HTTP destination through an HTTP proxy | Forward the HTTP request. The proxy can read the request and its origin headers. |
| HTTPS destination through an HTTP proxy | Open a [CONNECT tunnel](https://www.rfc-editor.org/rfc/rfc9110.html#section-9.3.6), then validate the destination certificate inside it. |
| TLS to the proxy itself | The DSL rejects `https://` proxy endpoints. For custom TLS, supply a configured [Ktor client](https://ktor.io/docs/client-proxy.html) to `HttpFetcher.withClient(client)`. |
| SOCKS5 | Use `protocol = ProxyProtocol.SOCKS5` or `proxy = "socks5://localhost:1080"`. Supported adapters send the destination name to the proxy. Use anonymous SOCKS5 only. |

An HTTPS destination does not encrypt the initial exchange with a plain HTTP proxy.
[Basic credentials are reversible](https://developer.mozilla.org/en-US/docs/Web/HTTP/Reference/Headers/Proxy-Authorization#basic_authentication).
Use a trusted transport to the gateway. Keep origin `Authorization` and proxy
[`Proxy-Authorization`](https://www.rfc-editor.org/rfc/rfc9110.html#section-11.7.2)
separate. Answer proxy challenges (407) only for the chosen proxy. Never use those
credentials for an origin challenge (401).

The following JVM and Android HTTP example uses two independent header scopes.
`X-Route` illustrates a gateway-specific field. Use the actual field documented by
your gateway. The standard connections above use the generated login and password.

```kotlin
request {
    url = "https://example.org/products"
    headers { "Accept-Language" to "de-DE" }
    proxy {
        host = proxyHost
        port = proxyPort
        connectHeaders { "X-Route" to routeValue }
    }
}
```

- The existing HTTP `headers` block targets the site. For browsers, scope supplied headers
  to the original scheme, host and effective port. Exclude cross-origin redirects, frames
  and resources. [Global browser headers](https://playwright.dev/java/docs/api/class-browsercontext#browser-context-set-extra-http-headers)
  alone cannot enforce that boundary.
- Send `connectHeaders` only when opening a tunnel. A tunnel can carry many requests.
  The default JVM and Android HTTP client rejects these headers for plain HTTP
  destinations. HTTPS redirects use the same route. A downgrade to HTTP stops at the
  redirect response. Browsers and SOCKS5 reject the option. [Forward proxies can pass unknown headers to the origin](https://www.rfc-editor.org/rfc/rfc9110.html#section-5.1).
- Reuse case-insensitive header replacement. Reject malformed fields, manual overrides
  of managed proxy authentication and transport-controlled fields such as `Host` and
  `Content-Length`. Redact credentials and tunnel header values from request strings,
  logs, errors and process diagnostics. Keep secrets out of command arguments.

## Backend support

An HTTP proxy can serve both HTTP and HTTPS destinations. The authentication column
refers to an HTTP proxy with username and password. A dash means the request option is
rejected before execution. Site headers in the browser DSL are scoped to the initial origin.

| Adapter | HTTP proxy | Authentication | Anonymous SOCKS5 | CONNECT headers | Site headers |
| --- | --- | --- | --- | --- | --- |
| `HttpFetcher` on JVM and Android (OkHttp) | Yes | Basic | Yes | HTTPS destinations | HTTP request headers |
| `HttpFetcher` on iOS (Darwin) and JS (Fetch) | — | — | — | — | Platform rules |
| [Playwright Chromium](../../browser/playwright/README.md) | Yes | Yes | Yes | — | Yes |
| [DOM on JVM](../../browser/dom/README.md) | Yes | Yes | — | — | Yes |
| [HtmlUnit](../../browser/htmlunit/README.md) | Yes | Yes | — | — | Yes |
| [Chromium CDP](../../browser/cdp/README.md) | Yes | Yes | Yes | — | Yes |
| [Lightpanda](../../browser/lightpanda/README.md), fetch and run | Yes | — | — | — | — |
| [Moli](../../browser/moli/README.md), with or without a wait | Yes | — | Yes | — | — |
| [Android WebView and WKWebView](../../browser/webview/README.md#proxies-on-mobile) | — | — | — | — | — |
| [Remote](../../browser/remote/README.md#proxy-profiles) | Named profile | Server only | Server only | — | — |

- JVM tests exercise HTTP, CONNECT, TLS validation and remote SOCKS5 name resolution.
  Android shares the OkHttp code. Android host and device tests cover HTTP forwarding
  and authentication. The default [Ktor engines](https://ktor.io/docs/client-proxy.html)
  on iOS and JS reject DSL proxies here.
- The HTTP cache retains at most 16 routes. Keys include the full configuration and
  redirect setting. Evicted clients close once the last active request finishes.
  Ordinary requests keep using the existing clients.
- Use a trusted SOCKS5 server configured for anonymous access. OkHttp uses the
  platform SOCKS implementation. If the server requires authentication, the JDK
  can consult the application authenticator or send the local username. The DSL
  rejects explicit SOCKS credentials and never installs a global authenticator.
- Chromium and HtmlUnit apply page headers to matching requests on each hop, including
  same-origin scripts and actions. Interception in Chromium covers the page target.
  Separate worker targets can make requests without these additional headers.
  HtmlUnit reserves the authenticated proxy's host and port to keep its credential
  store separate from site authentication.
- Lightpanda and Moli accept credentials through command arguments. The adapters
  reject that option to keep secrets out of process listings. Use IP authorization.
- Android proxy overrides apply to all WebViews. In an iOS simulator a loopback
  redirect bypassed a per-store proxy. Both mobile backends reject proxy requests.
  Use a remote profile when routing is required.

Inspect `backend.capabilities(request.steps).proxy` and `requestHeaders` without
installing or starting a browser. `backend.capabilities(request.steps).validate(request)`
checks the combination and throws `UnsupportedBrowserOption` for unsupported options.
The browser DSL, `asFetcher()` and each built-in backend perform this check. A custom
backend opts in by returning, for example,
`BrowserCapabilities("Example", proxy = ProxyCapabilities(http = true))` from
`capabilities(steps)`. Its own `render` must validate and apply every advertised option.

**A failed proxy never triggers a direct retry or automatic action replay.**
A forwarding proxy may return HTTP 407, while a failed tunnel may surface as a
transport failure. Timeouts and cancellation keep their normal semantics.

## Remote rendering

The [remote backend](../../browser/remote/README.md) makes two separate network trips.
The client sends a render job to the renderer. The renderer opens the page via its proxy.

```text
Client  ── authenticated job + profile name ──▶  RemoteRenderer
                                               └── browser ──▶ proxy ──▶ website
```

Register profiles on the server. Keep credentials in the server-owned `ProxyConfig`.
The [complete renderer example](../../browser/remote/README.md#proxy-profiles) includes a request policy.

```kotlin
RemoteRenderer(
    backend = PlaywrightBackend(),
    bearerToken = token,
    allowRequest = { it.proxyProfile == "residential-de" && it.url == productUrl },
    proxies = { register("residential-de", germanGateway) },
)
```

The client selects an authorized name. The renderer token authenticates only the job.

```kotlin
skrape(RemoteBackend(endpoint, token)) {
    request {
        url = productUrl
        proxyProfile = "residential-de"
        actions { waitFor(".products") }
    }
    response { htmlDocument { titleText } }
}
```

Accept only a profile name over the wire. Reject raw proxy configuration on remote calls
and profiles on local calls. Check the caller's permission for the profile, resolve it on
the server and validate the actual engine before rendering. Keep the existing request
policy, deadlines and concurrency limits. A profile requires protocol version 2 for both
the request and response. Jobs without a profile keep version 1. Reject
unknown, forbidden or incompatible profiles without a downgrade or repeat request.

## Implementation and verification

| Phase | Work in dependency order |
| --- | --- |
| 1 · Foundations | Start [#335](https://github.com/skrapeit/skrape.it/issues/335) shared DSL and [#336](https://github.com/skrapeit/skrape.it/issues/336) local fixtures independently. Add [#337](https://github.com/skrapeit/skrape.it/issues/337) browser validation after the DSL. |
| 1 · Adapters | Use the model and fixtures for [#338](https://github.com/skrapeit/skrape.it/issues/338) HTTP. Use validation and fixtures for [#339](https://github.com/skrapeit/skrape.it/issues/339) Playwright and [#340](https://github.com/skrapeit/skrape.it/issues/340) HtmlUnit. Verify all three in [#341](https://github.com/skrapeit/skrape.it/issues/341). |
| 2 · Additional engines | [#342](https://github.com/skrapeit/skrape.it/issues/342) Lightpanda, [#343](https://github.com/skrapeit/skrape.it/issues/343) Moli and [#346](https://github.com/skrapeit/skrape.it/issues/346) CDP. |
| 2 · Additional options | [#344](https://github.com/skrapeit/skrape.it/issues/344) tunnel headers, [#345](https://github.com/skrapeit/skrape.it/issues/345) browser origin headers, [#347](https://github.com/skrapeit/skrape.it/issues/347) SOCKS5 and [#348](https://github.com/skrapeit/skrape.it/issues/348) remote profiles. |
| Mobile | [#349](https://github.com/skrapeit/skrape.it/issues/349) native WebView isolation assessment. |

The [portable tests](../../fetcher/base/src/commonTest/kotlin/it/skrape/fetcher/ProxyTest.kt)
cover parsing, replacement, copying and redaction. To test a new adapter, create a
[`ProxyFixture`](../../test-utils/src/main/kotlin/it/skrape/test/ProxyFixture.kt) inside
`use { fixture -> … }`. Set the proxy to `fixture.endpoint` and load `fixture.url + "/page"`.
Compare `proxyRequests` and `originRequests` after the render. The proxy maps two
`.test` hosts to loopback servers. Its TLS certificate is trusted only by the test client.
The shared [browser contract](../../test-utils/src/main/kotlin/it/skrape/test/BrowserProxyContract.kt)
checks credentials, redirects, delayed fetches, actions and concurrent sessions.

Follow the [ABI checks](../../CONTRIBUTE.md#reviewing-public-api-changes) and run the
[independent consumers](../../examples/published-kmp/README.md) against staged artifacts.
[CI](../../.github/workflows/build.yml) also runs browser and Android smoke tests.
No paid account, real credential or external target is needed for these proxy tests.
