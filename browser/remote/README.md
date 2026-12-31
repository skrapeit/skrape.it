# Remote browser backend

Use a remote browser when your app needs a JavaScript page rendered on a different machine.
You can run [skrape{it} Browser](../dom/README.md#supported-hosts) on a Linux server
and send it the same actions from your JVM, Android, iOS or JavaScript client.
[See how remote rendering differs from a scheduled feed](../../docs/2.0/architecture.md#where-cloud-fits).

Keep your [extractor](../../docs/2.0/extractors.md) in JVM, Android, iOS or Kotlin/JS code. Send the URL and actions to a server and receive rendered HTML for local parsing. [Host your own renderer](#run-a-renderer) or use the [Cloud endpoint](https://docs.skrape.it/cloud) from a trusted server. Keep bearer tokens out of distributed apps.

[Configure Maven Central](../../docs/2.0/install.md) and keep all modules on the same version.

```kotlin
commonMain.dependencies {
    implementation("it.skrape:skrapeit-browser-remote:2.0.0-rc.3")
}
```

```kotlin
import kotlin.time.Duration.Companion.seconds
import it.skrape.browser.Key
import it.skrape.browser.extract
import it.skrape.browser.remote.RemoteBackend
import it.skrape.browser.skrape

suspend fun title(endpoint: String, token: String): String = skrape(RemoteBackend(endpoint, token)) {
    request {
        url = "https://www.wikipedia.org/"
        timeout = 15.seconds
        actions {
            waitFor("#searchInput")
            fill("#searchInput", "Kotlin (programming language)")
            press(Key.Enter)
            waitFor("#firstHeading")
        }
    }
    extract { "#firstHeading" { text } }
}
```

The request uses Kotlin `timeout` and the renderer accepts a `maxTimeout` of `30.seconds` by
default. Protocol version 1 still sends `timeoutMillis` as a positive JSON integer. The HTTP
transport allows an additional two seconds for the reply, capped at `Int.MAX_VALUE` milliseconds.
This does not extend the server-side render deadline. Cancelling the client call does not
cancel a render already accepted by the server. It can still submit a form or run a script.

The client reports unknown action and navigation support. The authenticated server checks
the entire sequence against its engine before rendering. If the engine rejects a step, the
server replies with HTTP 422 and its zero-based index as a JSON integer. The server
also reports this index for an unknown action type or key. Older servers may return
HTTP 400 for these requests. The client raises `UnsupportedBrowserAction` without echoing the form value or script. An invalid index or
a generic error from an older server remains a `BrowserFailure`. A deadline remains a
`BrowserTimeout`.

The renderer runs the configured engine's actions. It returns HTML, final URL and any navigation
metadata the engine supplies. Repeated headers and reported cookies survive the HTTP round trip.
An HTTP 504 from the renderer is reported as `BrowserTimeout`.

## Run a renderer

Use the [Chromium image example](../../examples/playwright-jvm/README.md#remote-renderer)
or register `RemoteRenderer` as a JVM `HttpHandler` in your own process. It accepts a
`BrowserBackend`, a bearer token and a policy for the requested URL and actions.
The handler requires authentication and bounds request size, render time and concurrent renders.

The shipped handler is intended for trusted clients on a loopback or private network. Its request
policy covers the initial URL and the requested actions. The browser can still follow redirects
and load resources from other origins. Apply network egress controls at the renderer when a
deployment must restrict those connections. For browser-hosted clients, place the renderer behind
your application's same-origin authenticated route and add the renderer token on the server.

## Proxy profiles

Register [proxy configurations](../../docs/decisions/0003-request-proxies.md) in the JVM
renderer. Use `allowRequest` to decide which profile, initial URL and actions the token
holder may use. This example requires the profile and permits a single read-only job.

```kotlin
val renderer = RemoteRenderer(
    backend = PlaywrightBackend(),
    bearerToken = token,
    allowRequest = { job ->
        job.proxyProfile == "residential-de" &&
            job.url == "https://example.org/" && job.steps.isEmpty()
    },
    proxies = {
        register("residential-de", gateway)
    },
)
```

From any supported client, select the profile in the browser DSL.

```kotlin
val title = skrape(RemoteBackend(endpoint, token)) {
    request {
        url = "https://example.org/"
        proxyProfile = "residential-de"
    }
    extract { titleText }
}
```

Only the profile name crosses the wire. The client-to-renderer connection uses its usual
transport. The server resolves the name after authorization and checks the local engine
before rendering. The client rejects raw proxy settings and page headers before sending
the job. Names start with an ASCII letter or digit and accept letters, digits, dots,
underscores and hyphens up to 128 characters.

Ordinary jobs keep protocol version 1. Jobs with a profile require version 2 on both
request and response. Unknown and forbidden profiles both return HTTP 403. An incompatible
engine returns HTTP 501 (`UnsupportedBrowserOption`). The client never retries without the
profile. See the [Playwright smoke test](../../examples/playwright-jvm/README.md) for a
working local setup.

## Wait for a page change over Remote v3

The [development build after rc.3](../../docs/releases/snapshot.md) adds an opt-in
plan endpoint. Mount `RemotePlanRenderer` on its own route, for example `/plan`.
Keep `RemoteRenderer` on the existing route for v1 and v2 clients. A JVM server
can wrap a configured `BrowserPlanExecutor` and restrict which plans it accepts.

```kotlin
import it.skrape.browser.BrowserCondition
import it.skrape.browser.BrowserOperation
import it.skrape.browser.BrowserPlanExecutor
import it.skrape.browser.BrowserStep
import it.skrape.browser.remote.RemotePlanRenderer

fun priceHandler(engine: BrowserPlanExecutor, token: String) =
    RemotePlanRenderer(engine, token, allowPlan = { plan ->
        plan.request.url == "https://shop.example/item" && plan.operations.all {
            when (it) {
                is BrowserOperation.Action -> it.step == BrowserStep.Click("#blue")
                is BrowserCondition.Text -> it.selector == "#price"
                else -> false
            }
        }
    })
```

Both the capability lookup and the submission require the same bearer token.
Keep the endpoint private and protect the transport. The server policy above
checks the initial URL and operations. Restrict redirects and subresources at
the network boundary as for the original renderer.

```kotlin
import it.skrape.browser.BrowserRequest
import it.skrape.browser.plan
import it.skrape.browser.remote.RemotePlanBackend
import it.skrape.browser.render
import kotlin.time.Duration.Companion.seconds

suspend fun bluePricePage(endpoint: String, token: String): String {
    val plan = BrowserRequest("https://shop.example/item", timeout = 10.seconds).plan {
        click("#blue")
        waitForText("#price", "19.95")
    }
    return RemotePlanBackend(endpoint, token).render(plan).html
}
```

The client sends a GET to the plan endpoint before each render. An executor must
declare each supported action explicitly. An unknown action set authorizes no
actions, even on a direct POST. The client checks exact
operation versions and advertised limits. A missing capability stops the call
before the POST. The server validates the entire submitted plan again before
running its first operation. The client never retries or switches endpoints.
Pointing the client at a v1/v2 renderer fails during lookup.

The v3 subset supports CSS waits, click, fill, Enter and conditions on text,
attributes, counts and visibility where the engine offers them. It rejects
scripts, proxies, proxy profiles and page headers. The limit is 64 operations
and a 64 KiB UTF-8 request. The renderer defaults to a 30-second ceiling and
two concurrent requests. Lookup, submission and response share the client's
timeout. The server receives the remaining milliseconds. A timeout or caller
cancellation cannot undo a submitted click.

HTTP 422 carries a zero-based operation index and a fixed reason. The client
checks the index and reports the step starting at one. Unsupported operations
raise `UnsupportedBrowserOperation`. An invalid rejection raises `BrowserFailure`.
Timeouts raise `BrowserTimeout` without exposing page values or remote error text.
See the [compatibility decision](../../docs/decisions/0009-browser-plans.md)
and [local protocol tests](src/jvmTest/kotlin/it/skrape/browser/remote/RemotePlanRendererTest.kt).

## Read a server-configured value

Use a dedicated v3 route for an application-owned expression on a trusted
page. Only the server chooses the code. Require bearer authentication,
protect the transport and limit outbound navigation, redirects and
subresources independently. This example allows one exact URL and no actions.

```kotlin
import it.skrape.browser.BrowserEvaluator
import it.skrape.browser.BrowserExpression
import it.skrape.browser.BrowserRequest
import it.skrape.browser.plan
import it.skrape.browser.remote.RemotePlanBackend
import it.skrape.browser.remote.RemotePlanRenderer

private const val item = "https://shop.example/item"

fun variantHandler(engine: BrowserEvaluator, token: String) = RemotePlanRenderer(
    backend = engine,
    evaluation = BrowserExpression("window.variant.sku", waitUntil = "window.ready === true"),
    bearerToken = token,
    allowPlan = { it.request.url == item && it.operations.isEmpty() },
)

suspend fun variantJson(endpoint: String, token: String): String {
    val result = RemotePlanBackend(endpoint, token).readResult(BrowserRequest(item).plan {})
    return result.json
}
```

GET advertises `result.json@1` and `resultSteps`. A read reserves one
operation, or two with a predicate. POST must request `"result":"result.json@1"`.
It cannot supply either source. Both sides check the plan limits. The client
verifies the returned index against the advertised steps and checks the JSON
again. The [local evaluation limits](../../docs/2.0/browser.md#read-a-javascript-value-with-its-page)
apply. Protect the snapshot and value together. An ordinary v3 renderer
rejects result requests even when its engine can evaluate. Existing v1 and
v2 clients keep their original routes.

## Local rendering options

- **Browser JavaScript** can inspect the current document or load a same-origin page in an iframe
  when the target allows framing. CORS can permit reading a fetch response from another origin.
  The iframe's DOM still follows the same-origin policy.
  [MDN same-origin policy](https://developer.mozilla.org/en-US/docs/Web/Security/Defenses/Same-origin_policy)
- **Node** can use jsdom or Happy DOM for trusted pages and supported DOM operations. Browser
  navigation and CSS layout coverage differ from a browser. Their JavaScript evaluation comes
  with Node's process privileges, so these are choices for trusted content.
  [jsdom limitations](https://github.com/jsdom/jsdom#unimplemented-parts-of-the-web-platform)
  · [Happy DOM JavaScript evaluation](https://github.com/capricorn86/happy-dom/blob/master/SECURITY.md)
- **Mobile** can render in an Android WebView or WKWebView without attaching it to the app's
  visible layout. The [mobile fixtures](../../examples/browser-poc/README.md#run-the-mobile-fixtures)
  show how that works while the app process is active. The operating system decides when a
  backgrounded app can keep running.
  [Android background execution](https://developer.android.com/about/versions/oreo/background)
  · [iOS background execution](https://developer.apple.com/documentation/uikit/extending-your-app-s-background-execution-time)
