# First Kotlin Multiplatform release

Status: Proposed for [#252](https://github.com/skrapeit/skrape.it/issues/252). Implementation is tracked in [#192](https://github.com/skrapeit/skrape.it/issues/192).

## Targets and capabilities

The first preview targets JVM, Android, iOS and Kotlin/JS. JVM covers desktop and server use. The common API parses strings, selects elements, runs assertions and fetches HTTP responses through suspending functions. Each advertised target must pass the checks below against published artifacts in a separate consumer.

| Target and runtime | Parser, selectors and assertions | Fetcher and response DSL | Local I/O and blocking APIs | JavaScript rendering | Required release check |
| --- | --- | --- | --- | --- | --- |
| `jvm` (JDK 17+) | Shared | Ktor, with OkHttp as the default candidate | Existing file/stream overloads and blocking wrappers in the JVM variant | Existing HtmlUnit via the JVM bundle or explicit dependency | Run shared and JVM integration tests. Compile and run independent Gradle and Maven consumers on JDK 17. |
| Android library (API 26+) | Shared | Ktor, with OkHttp as the default candidate | Existing JVM bundle is the compatibility path. Test Android use of that bundle separately. | Existing HtmlUnit through the compatibility path where the Android smoke test validates it | Resolve the AAR from a consumer's `commonMain`. Run parsing and real HTTP on an API 26 emulator and the current R8 release consumer. |
| `iosArm64`, `iosSimulatorArm64` | Shared | Ktor, with Darwin as the default candidate | Deferred | Deferred | Resolve and link both published variants in an independent KMP consumer on macOS. Run parsing and real HTTP on the Apple Silicon simulator. |
| `js`, Node.js | Shared | Ktor, using the Node.js runtime | Deferred | Deferred | Resolve and run the published consumer with Node against a local HTTP server. |
| `js`, browser | Shared | Ktor, for same-origin or CORS-permitted requests | Deferred | Deferred | Run the published consumer in a real browser. Test parsing, same-origin HTTP and a CORS-permitted response. |

Ksoup core 0.2.6 publishes JVM, Android, iOS device and Apple Silicon simulator, and JS variants. The Ktor 3.6.2 client, its default engine bundle and its coroutine dependency publish JVM, iOS and JS variants. Android can use the JVM Ktor artifacts with OkHttp. These are checks on published metadata. The library's complete dependency graph and runtime behavior are verified in [#262](https://github.com/skrapeit/skrape.it/issues/262) and [#264](https://github.com/skrapeit/skrape.it/issues/264). [Ksoup metadata](https://repo.maven.apache.org/maven2/com/fleeksoft/ksoup/ksoup/0.2.6/ksoup-0.2.6.module) · [Ktor default engine metadata](https://repo.maven.apache.org/maven2/io/ktor/ktor-client-engine-defaults/3.6.2/ktor-client-engine-defaults-3.6.2.module)

Defer `wasmJs`, desktop Native, `iosX64` and other targets until they have an explicit support and CI plan. For example, the default Ktor engine dependency for Linux Native uses Curl, which changes the installation and test requirements. [Ktor engines](https://ktor.io/docs/client-engines.html) · [Browser CORS](https://developer.mozilla.org/en-US/docs/Web/HTTP/Guides/CORS)

## Shared modules and platform boundaries

| Module | Responsibility |
| --- | --- |
| `dsl` | Shared DSL markers. Use this module to establish reusable KMP build conventions. |
| `base-fetcher` | Shared request, response, cookie and proxy models, suspend-based fetching and factory-based extraction. Use Kotlin's standard library for Base64 and invariant comparisons. Reuse Ktor's URL utilities if they preserve the DSL's encoding and resolution behavior. Java proxy conversion, reflection and blocking helpers belong in the JVM variant. |
| `html-parser` | Shared Ksoup-backed HTML/XML parsing, CSS selectors, `Doc` and `DocElement`. Keep the existing skrape{it} wrappers as the public API and encapsulate the parser's raw nodes. Keep `Result.htmlDocument` with the parser using the shared response model. Parse decoded strings everywhere. Keep Java file, stream and charset overloads in the JVM variant. Evaluate shared byte/source I/O when a caller needs it. |
| `assertions` | Shared DOM and HTTP assertions using the parser DSL and response models. |
| `async-fetcher` | Shared Ktor request/response mapping and execution. Evaluate Ktor's default engine bundle first and use explicit target dependencies when needed for predictable selection or configuration. Support an injected client, define who closes it and test engine-specific options. Browser headers, cookies, proxies and TLS are limited by the runtime. |
| `http-fetcher`, `browser-fetcher`, `ktor-extension`, `mock-mvc-extension` | Compatibility and framework integrations. Keep them out of the common graph. Move rendering behind the JVM compatibility path and avoid loading any browser code on the plain parsing path. |

The shared aggregate exposes `assertions` and `async-fetcher` plus the core modules needed by its API. `assertions` depends on `html-parser`, `dsl` and `base-fetcher`. `html-parser` depends on `dsl`, the shared `base-fetcher` and Ksoup. `async-fetcher` depends on `base-fetcher` and Ktor. `base-fetcher` uses `dsl` and `kotlinx-coroutines-core`. Keep the parser independent of HTTP engines and browser implementations. The legacy aggregate depends on the JVM variants and adds the blocking and browser fetchers.

Use the existing Kotlin 2.4.21, Gradle 9.7.1 and JDK 25 build toolchain for the first implementation and preserve the Java 17 runtime baseline. Test the project's Kotlin version in external consumers before documenting any lower compiler baseline. Use the Android-KMP library plugin from the project's AGP line for the AAR, with the example app remaining a consumer. Align Ktor and coroutine versions when the HTTP path is migrated, including the JVM Ktor extension. [Android KMP library plugin](https://developer.android.com/kotlin/multiplatform/plugin)

## Publication and migration

- Keep `it.skrape:skrapeit` as the JVM compatibility bundle. Introduce `it.skrape:skrapeit-kmp` as the entry point for Gradle `commonMain` and keep optional rendering out of that aggregate on every target.
- Keep the base names of the published module coordinates, such as `it.skrape:skrapeit-html-parser`, when converting modules. Gradle can select the target publication through the root metadata. Test the existing aggregate with Maven using its published POM. Document the concrete `-jvm` coordinates for direct Maven dependencies where needed. [KMP publication structure](https://kotlinlang.org/docs/multiplatform/multiplatform-publish-lib-setup.html#structure-of-publications)
- Target a major release for the breaking changes and publish an opt-in prerelease first. Preserve DSL names, imports and behavior where practical. Run the existing integration suites and compare public signatures before documenting compatibility.
- `Doc.document`, `DomTreeElement.element` and the raw DOM constructors currently expose Jsoup. Removing them breaks source and binary compatibility for direct callers and subclasses. Document how to use the wrapper DSL and identify any concrete use case that needs an explicit interop API before adding one.
- Move Java `File`, `InputStream` and `Charset` overloads to JVM code. Keep the existing overloads where practical, and test that common string overloads behave predictably in JVM calls using positional arguments, named arguments or defaults. Decode bytes at the input boundary and honor explicit encodings.
- Replace public `java.net.Proxy.Type` and the Java proxy builder surface with shared models. Supply JVM conversion where needed. Keep `HttpFetcher`, blocking and reflective extraction as JVM conveniences. On shared targets, use the suspending scraper and pass an explicit factory or instance to extraction.
- Publish to a temporary Maven repository and run separate consumers before the first Central preview. Check required artifacts, Gradle module metadata and POMs. Keep the existing signing setup. Use macOS for the Apple link and simulator checks.

## Rendering and earlier contributions

The release matrix distinguishes HTML fetching and parsing from executing a page's JavaScript. Keep the existing HtmlUnit compatibility path while [#260](https://github.com/skrapeit/skrape.it/issues/260) evaluates modern headless backends. Begin that research in parallel after agreeing on the target scope. Require repeatable headless startup on supported clean hosts without manual installation of a display server, browser, driver or native packages. Verify provisioning, timing and cleanup before adding a new renderer to the support matrix. Core previews can ship while this research and [#261](https://github.com/skrapeit/skrape.it/issues/261) advance.

Use [#196](https://github.com/skrapeit/skrape.it/pull/196) and [#209](https://github.com/skrapeit/skrape.it/pull/209) as references for Gradle, source sets, tests and compatibility. Review each useful piece against the current build and Ksoup-backed shared parser design. Evaluate [Johan Oskarsson's Chrome fetcher in #237](https://github.com/skrapeit/skrape.it/pull/237) as part of the rendering research. Preserve original commit authorship or justified co-author attribution when incorporating substantial code.

## Implementation order

1. Establish parser parity on JVM in [#253](https://github.com/skrapeit/skrape.it/issues/253). Include the boolean, empty and whitespace attribute cases fixed in [#265](https://github.com/skrapeit/skrape.it/pull/265).
2. In parallel, establish KMP conventions with `dsl` in [#254](https://github.com/skrapeit/skrape.it/issues/254) and start the headless research in #260.
3. Migrate the shared models and parser boundaries, then shared assertions and HTTP. Run the target checks before promoting any capability into the release matrix.
