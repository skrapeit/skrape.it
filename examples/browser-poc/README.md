# Browser backend experiments

The optional KMP example uses one request and action model for HtmlUnit, Lightpanda, Playwright, direct Chromium CDP, Android WebView, GeckoView and WKWebView.

## Repeat the live page checks

Use the pinned TodoMVC archive and the same loopback cases for
[Kotlin waits](../../docs/2.0/browser.md#wait-for-a-new-price-in-an-existing-element)
and [CLI interaction planning](https://github.com/skrapeit/skrape.it/issues/427).
Run from the repository root.

```sh
./gradlew -PbrowserPoc=true :examples:browser-poc:bundleCdp :browser:dom:prepareTodoMvc
java -cp 'examples/browser-poc/build/bundle-cdp/*' it.skrape.browserpoc.ConditionCheckKt browser/dom/build/todomvc/*.zip 20
```

This runs the bundled JVM worker directly and through an authenticated Remote
v3 round trip. Set `SKRAPE_CHROMIUM` or `SKRAPE_BLOOD` to a verified executable
to include that direct CDP adapter. To isolate one engine, set
`SKRAPE_CONDITIONS_ENGINE` to `dom`, `remote-dom`, `chromium` or `blood`.

[ConditionCheck](src/jvmMain/kotlin/it/skrape/browserpoc/ConditionCheck.kt)
starts at 489.00, selects the large variant once and expects 499.00 and its
SKU. On Backbone and Preact it adds one item, waits for one checkbox and
observes the remaining count change from 1 to 0 and back to 1. A fixture
listener records each pre-click count independently. The wait never reads
that audit log. Duplicate clicks and stale results fail the run.

## Browser actions DSL

Select a browser backend and put ordered actions in `request`. Import `it.skrape.browser.extract`
to read rendered HTML and `it.skrape.browser.skrape` for the session. Use `response` for the final
URL and optional navigation metadata. Check [the capability matrix](../../docs/2.0/browser.md#choose-a-browser-before-rendering)
before using `asFetcher()`. Only a matching HTTP response can produce a `SkrapeResponse`.

```kotlin
val title = skrape(HtmlUnitBackend()) {
    request {
        url = "https://www.wikipedia.org/"
        actions {
            waitFor("#searchInput")
            fill("#searchInput", "Kotlin (programming language)")
            click("#search-form button[type=submit]")
            waitFor("#firstHeading")
        }
    }
    extract { "#firstHeading" { text } }
}
```

The first `response` or `extract` runs the recorded steps in order. Later reads share the same
snapshot or failure. Call `render()` to replay all actions explicitly. Document links resolve
against the final URL. `fill` replaces the field value. `waitFor` uses the request's time limit.

Use `press(Key.Enter)` after `fill` to submit through the focused field.

```kotlin
actions {
    waitFor("#searchInput")
    fill("#searchInput", "Kotlin (programming language)")
    press(Key.Enter)
    waitFor("#firstHeading")
}
```

On the JVM, HtmlUnit, Playwright, Lightpanda and direct CDP support `press(Key.Enter)`. The WebView and GeckoView adapters report it as unsupported before navigation. Lightpanda and Playwright passed the live Wikipedia keyboard case, as did HtmlUnit in the follow-up run below.

Use `javascript("""…""")` for page operations beyond the named actions. It runs in the current page, in order with the other steps. The string parameter carries IntelliJ's `@Language("JavaScript")` annotation. A script can start asynchronous work, then a later `waitFor` can observe the resulting element.

```kotlin
actions {
    waitFor("#searchInput")
    javascript("""
        const field = document.querySelector('#searchInput')
        field.setAttribute('data-ready', 'true')
    """)
    waitFor("#searchInput[data-ready=true]")
}
```

HtmlUnit, Playwright, Lightpanda, direct CDP, Android WebView, WKWebView and GeckoView implement this action. GeckoView uses the bundled extension to run the script in the page context. A page policy that blocks `eval` results in a script error. The authenticated remote fixture forwards the same action to its selected engine. [Firefox content scripts](https://developer.mozilla.org/en-US/docs/Mozilla/Add-ons/WebExtensions/Content_scripts#using_eval_in_content_scripts)

## Run the desktop comparison

The JVM example uses [browser-fixtures 0.2.0](https://github.com/skrape-it/browser-fixtures/releases/tag/v0.2.0)
to serve deterministic pages on loopback. The example and the opt-in skrape{it} Browser compatibility suite
resolve the small test JAR from GitHub Releases. After the first build the bundled server works offline.

From the repository root, build the JVM classpath and run the local fixtures.

```sh
./gradlew -PbrowserPoc=true :examples:browser-poc:bundle
poc_cp='examples/browser-poc/build/bundle/*'
export PLAYWRIGHT_BROWSERS_PATH="$PWD/examples/browser-poc/build/browser-cache"
java -cp "$poc_cp" com.microsoft.playwright.CLI install --only-shell chromium
export SKRAPE_LIGHTPANDA=/absolute/path/to/lightpanda
export SKRAPE_CHROMIUM=/absolute/path/to/chrome-headless-shell
java -cp "$poc_cp" it.skrape.browserpoc.MainKt compare
```

Set `SKRAPE_LIGHTPANDA` to a compatible Lightpanda executable for your OS and architecture. The Playwright install command is a separate provisioning step and the comparison uses the preseeded cache. To move it offline, copy the JVM bundle and the cache to a compatible target and set `PLAYWRIGHT_BROWSERS_PATH` to the copied cache. Set `SKRAPE_CHROMIUM` to enable direct CDP and make Playwright use the same executable for the comparison. Chromium also needs the system libraries for the target Linux distribution. [Lightpanda binaries](https://github.com/lightpanda-io/browser/releases/latest) · [Playwright provisioning](https://playwright.dev/java/docs/browsers)

Pass backend names after `compare` to run a subset. Run `render <backend> <url> [ready-css-selector]` to print the DOM for a page of your choice. The comparison continues after errors so each backend reports its own outcome. It covers the existing skrape.it DSL, navigation metadata, repeated response headers, delayed module imports and fetch, form input, click and Enter submission, and selector timeouts. Per-scenario timings include process startup and are diagnostic.

```sh
java -cp "$poc_cp" it.skrape.browserpoc.MainKt compare lightpanda playwright cdp
java -cp "$poc_cp" it.skrape.browserpoc.MainKt render lightpanda 'https://example.org/' h1
```

To run CDP with no Playwright driver files on the JVM classpath, use the smaller bundle. Chromium is a separate file set.

    ./gradlew -PbrowserPoc=true :examples:browser-poc:bundleCdp
    java -cp 'examples/browser-poc/build/bundle-cdp/*' it.skrape.browserpoc.MainKt compare cdp

## Check a supplied Blood Browser executable

Use the same CDP bundle with your own trusted binary in an isolated environment with
loopback access and external networking disabled. The [CDP adapter](../../browser/cdp/README.md)
communicates over a private pipe. The example uses only the supplied executable.

```sh
export SKRAPE_BLOOD=/absolute/path/to/blood-browser
java -cp 'examples/browser-poc/build/bundle-cdp/*' it.skrape.browserpoc.MainKt compare blood
```

The explicit `blood` argument runs seven local scenarios, including browser-dispatched input
and a selector timeout after the page signals readiness. Missing or unusable executables,
partial results and failed Blood scenarios cause a nonzero exit. The default `compare` list
stays unchanged. For a versioned report including all 13 TodoMVC apps, use
[Blood qualification](benchmark.md#qualify-blood-browser).

## Measure local browser workflows

Use the [offline comparison](benchmark.md) for a correctness run or a repeatable comparison of
domBrowser, Chromium and an optional supplied Blood executable. It checks the result of every
action sequence, exercises the 13 pinned TodoMVC apps and writes the observations and failures to JSON.

## Compare Moli through CDP and fetch

Build the CDP bundle and supply the [Moli v1.1.31 binary](https://github.com/lexmount/moli/releases/tag/v1.1.31).

```sh
./gradlew -PbrowserPoc=true :examples:browser-poc:bundleCdp
export SKRAPE_MOLI=/absolute/path/to/moli
export SKRAPE_MOLI_CDP="$PWD/examples/browser-poc/moli-cdp.sh"
java -cp 'examples/browser-poc/build/bundle-cdp/*' it.skrape.browserpoc.MainKt compare moli-cdp moli-fetch
```

The launcher runs Moli through the existing CDP adapter. The
[Moli fetch adapter](../../browser/moli/README.md) covers render-only requests
and a single selector wait. The interactive scenarios exercise CDP's browser-dispatched
input. Timings include process startup and are diagnostic.

## Run the mobile fixtures

Keep the following JVM process running from the repository root. The server serves the fixture pages. The [WebView backends](../../browser/webview/README.md) execute JavaScript inside the test app's detached system WebView. The fixture verifies the changed form value server-side and returns a second HTML document for the adapter to read.

```sh
java -cp 'examples/browser-poc/build/bundle/*' it.skrape.browserpoc.MainKt serve-fixtures
```

On Android, set `ANDROID_HOME` to the SDK and boot an emulator. Route its loopback port to the fixture and run the instrumentation test.

```sh
adb reverse tcp:38716 tcp:38716
./gradlew -PbrowserPoc=true :examples:browser-poc:connectedAndroidDeviceTest
```

On an ARM64 Android emulator or device, add the GeckoView flag while the fixtures and port forwarding are active. This runs the regular WebView test and the headless GeckoSession test against the same page. It also checks GeckoView error reporting when the page blocks script evaluation via Content Security Policy.

    ./gradlew -PbrowserPoc=true -PbrowserPocGecko=true :examples:browser-poc:connectedAndroidDeviceTest

The example uses the pinned stable GeckoView from the version catalog. It requires compile SDK 37.2 and ships the ARM64 engine. [Mozilla Maven artifacts](https://maven.mozilla.org/maven2/org/mozilla/geckoview/geckoview-omni-arm64-v8a/) · [GeckoView setup](https://source.firefox.dev/docs/mobile/android/geckoview/consumer/geckoview-quick-start.html)

After the Android tests, remove the port forwarding with `adb reverse --remove tcp:38716`.

On macOS, boot an arm64 iOS simulator. The smoke test runs the Kotlin backend inside a small UIKit app. Its visible host view is empty while WKWebView renders independently in the same app.

    export DEVELOPER_DIR=/Applications/Xcode.app/Contents/Developer
    ./gradlew -PbrowserPoc=true :examples:browser-poc:linkDebugFrameworkIosSimulatorArm64
    sh examples/browser-poc/ios-smoke/run.sh booted

## Try the remote backend from Kotlin/JS

With the chosen local browser configured, start the published [Remote renderer](../../browser/remote/README.md) on loopback. It accepts requests for the two local fixtures with bearer token `fixture`.

    java -cp 'examples/browser-poc/build/bundle/*' it.skrape.browserpoc.MainKt serve-remote lightpanda

Then run the Kotlin/JS test on Node from a second terminal. The test fetches the rendered DOM through the same skrape.it interface and submits the form with selector actions. A browser-hosted JS consumer needs the renderer endpoint on its origin or a deployment with explicit CORS.

    ./gradlew -PbrowserPoc=true :examples:browser-poc:jsNodeTest

## Backend differences

`BrowserBackend` is the shared rendering and interaction interface. Concrete names such as `HtmlUnitBackend`, `LightpandaBackend`, `PlaywrightBackend` and `CdpBackend` make the runtime choice visible where the caller selects it. The same `skrape(browser)` DSL works with each. The shared API lives in `skrapeit-browser`, and the JVM HtmlUnit implementation lives in `skrapeit-browser-htmlunit`.

- The comparison uses the [Lightpanda module](../../browser/lightpanda/README.md). The render-only path exposes HTTP metadata. Interactive scripts return the final DOM and URL.
- The comparison uses the [published Playwright module](../../browser/playwright/README.md). It returns the DOM and URL after the actions, with HTTP metadata for the resulting document when available.
- The comparison uses the [direct CDP module](../../browser/cdp/README.md). It starts Chromium with a temporary profile and a private DevTools pipe. It supports CSS waits, text fields and center-point clicks and captures HTTP metadata for the resulting document.
- GeckoView opens a headless GeckoSession with a per-request storage context. A bundled WebExtension implements the same DOM actions and returns HTML and URL. The current bridge does not expose navigation HTTP metadata or continue scripted steps across document replacement. [GeckoView WebExtensions](https://source.firefox.dev/docs/mobile/android/geckoview/consumer/web-extensions.html)
- `HtmlUnitBackend` runs actions in one JVM `WebClient` session and returns the DOM, URL and HTTP metadata from the final page. It needs no separate browser executable. The same path handles render-only and interactive requests and preserves repeated navigation response headers.
- Android WebView provides HTTP metadata on the HTTP error callback. For a successful load it returns the DOM and URL. WKWebView reads metadata from its navigation-response delegate. The mobile adapters use JavaScript DOM actions, which model form events and clicks without simulating a system input device.
- The example uses explicit, local browser binaries and starts a fresh browser per request on the desktop. The remote fixture exposes the production request and snapshot contract for the two loopback pages.

## Observed results

| Backend | Environment | Fixture outcome |
| --- | --- | --- |
| HtmlUnit 2.63.0 | macOS ARM64 and Ubuntu ARM64 | The static page, final response status, custom header and both cookies were available. The delayed module marker was absent. The plain form passed by click and Enter on macOS ARM64. |
| Playwright 1.65.2 with preseeded Chromium | macOS ARM64 and JDK 17 | All five desktop scenarios passed. |
| Playwright 1.65.2 | Plain Temurin 21 JRE on Ubuntu ARM64 | The bundled driver could not start. This is the minimal image used for the earlier native-library comparison. |
| Direct CDP with the same Chromium 159 headless shell | macOS ARM64 and JDK 17 | All five desktop scenarios passed with the full bundle and the Playwright-free bundle. |
| Direct CDP with Chromium 159 headless shell | Plain Temurin 21 JRE on Ubuntu ARM64 | Chromium itself failed to load. Its missing libraries included GLib, NSS, GBM, X11 and ALSA. |
| Lightpanda 1.0.7 | macOS ARM64 and the same Ubuntu ARM64 image | All five desktop scenarios passed. The Linux run used a non-root container with its external network disabled. |
| Android WebView 128.0.6613.88 | Android API 36 ARM64 emulator | The detached view captured HTTP 418 and submitted the value changed by the script. |
| GeckoView 153.0.20260810162159 | Android API 36 ARM64 emulator | The headless session submitted the value changed by the script. On the strict CSP fixture the rejected evaluation reached the caller as an error. |
| WKWebView | iOS 18.3, arm64 simulator | The detached view captured HTTP 418 and submitted the value changed by the script inside the UIKit app. The standalone Kotlin/Native test process timed out in an earlier run. |
| RemoteBackend | Kotlin/JS on Node with local Lightpanda server | The client received HTTP 418 and both cookies via `skrape()`, rendered the delayed module and submitted the form. |

Chromium through either CDP or Playwright and Lightpanda reported `isTrusted=true` for both the form input and the click in this fixture. The mobile adapters use DOM-generated events. The full JVM bundle weighed 245.5 MiB and the CDP bundle 22.1 MiB, excluding Chromium in both cases. The GeckoView ARM64 AAR weighed 85.8 MiB. The local instrumentation APK grew from 7.6 MiB to 190.3 MiB with GeckoView enabled. Release app sizes depend on Android packaging and ABI splits. These results cover the checked-in fixtures.

## Which backends are worth carrying forward

| Use case | Backend | Trade-off |
| --- | --- | --- |
| The same browser behavior from Desktop, Android, iOS and Kotlin/JS | Remote API with a single engine on the server | One engine version, packaging target and behavior profile. Requires connectivity to the renderer. Browser clients need a same-origin endpoint or CORS. This PoC validates the wire contract under Node, with the server limited to fixtures. |
| Broad local desktop/server compatibility | Playwright and a pinned Chromium runtime | Ready-made locators, input, waits, browser contexts and response inspection. Includes a driver runtime and Chromium. Linux distributions still need a validated native dependency bundle or image. |
| Smaller desktop JVM distribution with explicit Chromium control | Direct CDP | The same Chromium engine and browser-dispatched input without the Playwright/JVM driver artifacts. skrape.it owns process supervision, protocol versioning, network-event correlation and interaction semantics. Chromium's native dependencies remain. |
| Local rendering in a slim Linux image | Lightpanda | A single supplied executable started on the minimal image used here and covered every desktop fixture. Browser compatibility needs testing on target pages. Builds have a glibc baseline and AGPL-3.0-only licensing. [Lightpanda platforms](https://github.com/lightpanda-io/browser/blob/1.0.7/README.md) · [Lightpanda license](https://github.com/lightpanda-io/browser/blob/1.0.7/LICENSING.md) |
| Local mobile DOM and form interactions with a small app footprint | Android WebView and WKWebView | The OS supplies and updates the engines. Provider versions, UI lifecycle and available HTTP metadata differ by platform. |
| Local Android with a versioned Firefox engine | GeckoView | The app controls the bundled engine version and can test Gecko behavior even where the installed WebView differs. This adds an ABI-specific payload, runtime lifecycle and an extension bridge. |
| JVM-only rendering and standard forms with a simple dependency | HtmlUnit | Runs standard form actions without a separate browser executable. The delayed ES module fixture still lacked its DOM marker. |

The most reusable contract is the shared request, actions and snapshot. For a public API, keep navigation metadata optional and document input semantics per backend. A single remote endpoint can standardize the engine for connected clients. For local or offline use, the results favor optional adapters selected by platform and capability.

## Live website comparison

Run the public-site suite after setting the same browser paths as above.

    ./gradlew -PbrowserPoc=true :examples:browser-poc:run --args='live'

Pass case IDs to rerun a subset, for example `--args='live wikipedia-form openfreemap-style'`. Each case runs the same actions DSL with a 15-second deadline in a fresh session. By default the suite compares Lightpanda and Playwright, and adds CDP when `SKRAPE_CHROMIUM` is set. Repeat `--backend=<name>` to select specific backends. The cases submit public searches or change local UI state. The map check verifies initialization and a style change in the DOM.

### Observed on macOS ARM64, 2026-12-11

Lightpanda 1.0.7 and Playwright Java 1.65.2. Playwright and direct CDP used the same Chromium 159.0.8154.6 Headless Shell binary.

| Case | Lightpanda | Playwright | Direct CDP |
| --- | --- | --- | --- |
| [Hacker News Search](https://hn.algolia.com/) `hn-search`. Replace the query and verify the updated Algolia result. | Pass | Pass | Pass |
| [Wikipedia](https://www.wikipedia.org/) `wikipedia-form`. Fill the search, click submit, verify the Kotlin article. | Pass | Pass | Pass |
| [Our World in Data](https://ourworldindata.org/grapher/life-expectancy) `owid-table`. Click Table and verify the data rows. | Pass | Pass | Pass |
| [MDN](https://developer.mozilla.org/en-US/search?q=grid) `mdn-theme`. Click the theme control in an open shadow root and verify the menu opens. | Selector timeout | Pass | Selector timeout |
| [OpenFreeMap](https://openfreemap.org/) `openfreemap-style`. Initialize the MapLibre canvas and switch to the Bright style. | No WebGL2 context | Pass | No WebGL2 context with the default launch profile. Pass with the Metal launch profile. |

- The Wikipedia form reached the same programming-language article under two URL paths. The assertion checks the destination host, the heading and article content.
- On MDN, Lightpanda exposed the open shadow root. A supplemental call to its page evaluator resolved the button through `shadowRoot` and opened the menu. The shared CSS selector path timed out. Playwright handled that path directly. The direct CDP version in this run used `document.querySelector`.
- OpenFreeMap initialized and changed style under Playwright's default launch profile. A control run filtering just the default SwiftShader fallback flag lost WebGL2 and the map canvas. Direct CDP passed the same case when launched on this Mac with `--enable-gpu --use-angle=metal --window-size=1280,720` through a Chromium wrapper configured with `SKRAPE_CHROMIUM`. Lightpanda returned no WebGL2 context. The 1.0.7 release describes its experimental WebGL option as a context that draws nothing. [MapLibre rendering](https://maplibre.org/maplibre-gl-js/docs/) · [Chromium SwiftShader policy](https://chromium.googlesource.com/chromium/src/+/main/components/policy/resources/templates/policy_definitions/Miscellaneous/EnableUnsafeSwiftShader.yaml) · [Lightpanda 1.0.7](https://github.com/lightpanda-io/browser/releases/tag/1.0.7)

Lightpanda covered the three ordinary DOM workflows in the shared run, including dynamic search and a cross-origin portal form navigation. Playwright handled the open shadow root. WebGL requires a working GPU configuration. These observations apply to the chosen public pages and launch profiles. See the [CDP guide](../../browser/cdp/README.md) for current selector behavior.

### HtmlUnit Wikipedia follow-up on macOS ARM64

HtmlUnit 2.63.0 on JDK 17 reached the Kotlin article in both cases. `wikipedia-form` clicks the submit button and `wikipedia-enter` presses Enter on the focused search field. Both cases verify the final URL, heading and article content. Run the same two cases without provisioning any browser binaries.

    ./gradlew -PbrowserPoc=true :examples:browser-poc:run --args='live --backend=htmlunit wikipedia-form wikipedia-enter'
