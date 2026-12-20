# First Kotlin Multiplatform release

Status: Accepted for the 2.0.0 release. Implementation is tracked in [#192](https://github.com/skrapeit/skrape.it/issues/192) and [#252](https://github.com/skrapeit/skrape.it/issues/252).

[Current packages and targets](../2.0/install.md#packages-and-targets) · [Browser engines](../2.0/browser.md)

## Targets and capabilities

The first multiplatform release targets JVM, Android, iOS and Kotlin/JS. JVM covers desktop and server use. The common API parses strings, selects elements, runs assertions and fetches HTTP responses through suspending functions. Each advertised target must pass the checks below against published artifacts in a separate consumer.

| Target and runtime | Parser, selectors and assertions | Fetcher and response DSL | Local I/O and blocking APIs | JavaScript rendering | Required release check |
| --- | --- | --- | --- | --- | --- |
| `jvm` (JDK 17+) | Shared | Ktor, with OkHttp as the default candidate | Application I/O and suspend entry points | Optional JVM HtmlUnit, Playwright, CDP, Lightpanda, Moli and DOM. Remote client also available. | Run shared and JVM integration tests. Compile and run independent Gradle and Maven consumers on JDK 17. |
| Android library (API 28+) | Shared | Ktor, with OkHttp as the default candidate | Application I/O and suspend entry points | Optional Android WebView or Remote. | Resolve the AAR from a consumer's `commonMain`. Run parsing and real HTTP on an API 28 emulator and the current R8 release consumer. |
| `iosArm64`, `iosSimulatorArm64` | Shared | Ktor, with Darwin as the default candidate | Deferred | Optional WKWebView or Remote. | Resolve and link both published variants in an independent KMP consumer on macOS. Run parsing and real HTTP on the Apple Silicon simulator. |
| `js`, Node.js | Shared | Ktor, using the Node.js runtime | Deferred | Optional Remote. | Resolve and run the published consumer with Node against a local HTTP server. |
| `js`, browser | Shared | Ktor, for same-origin or CORS-permitted requests | Deferred | Optional Remote. | Run the published consumer in a real browser. Test parsing, same-origin HTTP and a CORS-permitted response. |

The Ktor 3.6.2 client, its default engine bundle and its coroutine dependency publish JVM, iOS and JS variants. Android can use the JVM Ktor artifacts with OkHttp. These are checks on published metadata. The library's complete dependency graph and runtime behavior are verified in [#262](https://github.com/skrapeit/skrape.it/issues/262) and [#264](https://github.com/skrapeit/skrape.it/issues/264). [Ktor default engine metadata](https://repo.maven.apache.org/maven2/io/ktor/ktor-client-engine-defaults/3.6.2/ktor-client-engine-defaults-3.6.2.module)

The [standalone HTML parser](../../html-parser/README.md) and DSL also publish Native and WebAssembly variants. CI checks their artifacts separately. Keep the HTTP stack and aggregate artifact on the original targets. For example, the default Ktor engine dependency for Linux Native uses Curl, which changes the installation and test requirements. [Ktor engines](https://ktor.io/docs/client-engines.html) · [Browser CORS](https://developer.mozilla.org/en-US/docs/Web/HTTP/Guides/CORS)

## Shared modules and platform boundaries

| Module | Responsibility |
| --- | --- |
| `dsl` | Shared DSL markers and operational failure types for independent parser, HTTP and browser consumers. Use this module to establish reusable KMP build conventions. |
| `fetcher/base` | Shared request and response models, suspend-based fetching and the `response` DSL. Use Kotlin's standard library for Base64 and invariant comparisons. Reuse Ktor's URL utilities for encoding and resolution. |
| `html-parser` | Shared HTML/XML parsing, CSS selectors, `Doc`, `DocElement` and reusable extractors. Encapsulate the parser's raw nodes. Parse decoded strings. Evaluate shared byte/source I/O when a caller needs it. |
| `assertions` | Shared DOM and HTTP assertions using the parser DSL and response models. |
| `assertions/kotlinx-html` | Optional HTML matchers for all KMP targets. The module depends on `assertions` and exposes the kotlinx.html DSL only to consumers that select it. |
| `fetcher/async` | Shared Ktor request/response mapping and execution. Evaluate Ktor's default engine bundle first and use explicit target dependencies when needed for predictable selection or configuration. Support an injected client, define who closes it and test engine-specific options. Browser headers, cookies, proxies and TLS are limited by the runtime. |
| `browser`, `browser/htmlunit`, `extension/ktor`, `extension/mock-mvc` | Optional rendering and framework integrations. Keep them out of the main artifact's dependency graph. Use the suspend-based HTTP API in place of the blocking `http-fetcher`. |

The shared aggregate exposes `assertions` and `fetcher/async` plus the core modules needed by its API. `assertions` depends on `html-parser`, `dsl` and `fetcher/base`. `html-parser` depends only on `dsl`. The aggregate provides `Scraper.extract`, `SkrapeResponse.document` and `SkrapeResponse.htmlDocument` so parsing strings never requires `fetcher/base` or Ktor. `fetcher/async` depends on `fetcher/base` and Ktor. Keep the parser independent of HTTP engines and browser implementations.

Use the existing Kotlin 2.5.0, Gradle 9.9.4 and JDK 25 build toolchain for the first implementation and preserve the Java 17 runtime baseline. Test the project's Kotlin version in external consumers before documenting any lower compiler baseline. Use the Android-KMP library plugin from the project's AGP line for the AAR, with the example app remaining a consumer. Align Ktor and coroutine versions when the HTTP path is migrated, including the JVM Ktor extension. [Android KMP library plugin](https://developer.android.com/kotlin/multiplatform/plugin)

### Supported extension points

| Area | Public contract | Implementation boundary |
| --- | --- | --- |
| Parsing | `htmlDocument` and `xmlDocument` return `Doc`. `CssSelectable`, `CssSelector` and `DocElement` support selector blocks and application-defined extensions. | The parser owns raw nodes, selector creation and the document used for lookup. |
| Assertions | Typed matchers, status and media type enums, and the optional kotlinx.html matchers. | Error formatting and predicate helpers are internal. Custom matchers throw `AssertionError`. |
| HTTP | Implement `Fetcher<T>` or `Authentication`. Construct requests, responses, statuses and cookies. Use `requestTimeoutMillis` for compatible engine limits. | `Scraper`, URL, query, header, body, JSON and form receivers remain public types for DSL extensions. Their lifetimes belong to the DSL. The URL builder holds query state outside its constructor, so copying it would lose parameters. |
| Browsers | Implement `BrowserBackend`. Use the public request, step, capability, navigation and snapshot types. | The DSL constructs action builders and scraping sessions. Driver installers, internal protocol codecs and platform bridges remain private or internal. |
| Integrations | `HttpResponse.expectHtml` and `ResultActions.andExpectHtml` expose the respective framework receiver only through its optional module. | Application code works with the same `Doc` selection API. |

### Ktor integration

Keep `ktor-client-core` public at two boundaries. The aggregate re-exports the async fetcher.
Its `HttpFetcher.withClient(HttpClient)` accepts a caller-owned client so applications can
reuse their engine and configure redirects, TLS, proxies and the timeout plugin. The caller
closes this client. The separate `skrapeit-extension-ktor` module extends `HttpResponse`
with `expectHtml` for Ktor applications and tests. The Ktor imports stay the same.
Earlier snapshot users must switch the skrape.it import from `AsyncFetcher` to `HttpFetcher`. The default `skrape { … }` entry point needs no explicit client configuration.

| Module | Implementation dependency | Purpose |
| --- | --- | --- |
| `fetcher/base` | `ktor-http` | URL parsing, query and form encoding |
| `fetcher/async` | `ktor-client-engine-defaults` | Platform HTTP engines |
| `browser` | `ktor-http` | Navigation cookie origins |
| `browser/dom` | `ktor-http` and, on JVM, `fetcher/async` | Shared session policy and a single-hop JVM transport |
| `browser/remote` | `fetcher/async` | Transport through the fetcher and mapping of shared timeout failures |

[Publication verification](../../tools/verification/src/main/kotlin/it/skrape/verification/Publication.kt) checks direct
Ktor dependencies in Gradle metadata and Maven POMs. JVM, Android and JS separate API from
runtime dependencies. KMP root metadata and Native link variants include implementation
dependencies. A Native compile dependency alone does not make a type part of a public
Kotlin signature. The root KMP POM uses runtime scope. Maven JVM clients select the
`-jvm` POM, where client core has compile scope and engine defaults have runtime scope.

## Publication and migration

- Publish `it.skrape:skrapeit:2.0.0` as the entry point for Gradle `commonMain`. Gradle selects the correct target variant from the root metadata. Maven JVM consumers use the published `it.skrape:skrapeit-jvm` artifact. [KMP publication structure](https://kotlinlang.org/docs/multiplatform/multiplatform-publish-lib-setup.html#structure-of-publications)
- Publish a prerelease for consumer validation before 2.0.0. Use the 2.0.0 API and module boundaries throughout. Existing signatures, binary compatibility and module coordinates may change.
- `Doc.document`, `DomTreeElement.element` and the raw DOM constructors exposed Jsoup in 1.x. Removing them breaks source and binary compatibility for direct callers and subclasses. Document how to use the wrapper DSL and identify any concrete use case that needs an explicit interop API before adding one.
- Parse decoded strings through the same API on all targets. Decode bytes at the input boundary and honor explicit encodings. Let callers use the file and stream APIs of their platform.
- Keep engine and TLS configuration in the Ktor client. Return HTML values from `extract` and read HTTP metadata inside `response`.
- Publish to a temporary Maven repository and run separate consumers before the first Central preview. Check required artifacts, Gradle module metadata and POMs. Keep the existing signing setup. Use macOS for the Apple link and simulator checks.

## Rendering and earlier contributions

The release matrix distinguishes HTTP fetching and parsing from executing a page's JavaScript. The
optional [browser backends](../2.0/browser.md) use the shared Actions DSL.
On the JVM, HtmlUnit runs in-process and direct CDP takes a supplied executable. Playwright,
Lightpanda and [Moli](../../browser/moli/README.md) can provision their runtimes.
Chromium on Linux needs compatible system libraries.
[DOM](../../browser/dom/README.md) bundles QuickJS-NG for supported Linux and macOS JVMs.
Other targets can inject their own renderer and transport into the shared session.
Android and iOS use their [system WebViews](../../browser/webview/README.md). Kotlin/JS can use
the [Remote backend](../../browser/remote/README.md) with a JVM renderer. See the
[headless rendering decision](0002-headless-rendering.md) for the comparison and its test environments.

Use [#196](https://github.com/skrapeit/skrape.it/pull/196) and [#209](https://github.com/skrapeit/skrape.it/pull/209) as references for Gradle, source sets, tests and compatibility. Review each useful piece against the current build and shared parser design. Evaluate [Johan Oskarsson's Chrome fetcher in #237](https://github.com/skrapeit/skrape.it/pull/237) as part of the rendering research. Preserve original commit authorship or justified co-author attribution when incorporating substantial code.

## Implementation order

1. Establish parser parity on JVM in [#253](https://github.com/skrapeit/skrape.it/issues/253). Include the boolean, empty and whitespace attribute cases fixed in [#265](https://github.com/skrapeit/skrape.it/pull/265).
2. In parallel, establish KMP conventions with `dsl` in [#254](https://github.com/skrapeit/skrape.it/issues/254) and start the headless research in #260.
3. Migrate the shared models and parser boundaries, then shared assertions and HTTP. Run the target checks before promoting any capability into the release matrix.
