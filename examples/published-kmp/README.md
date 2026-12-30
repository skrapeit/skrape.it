# Published Kotlin Multiplatform consumer

The `parser` subproject resolves only `skrapeit-html-parser`. It compiles against all 17 publications independently of the HTTP stack. Run `:parser:assemble :parser:macosArm64Test :parser:wasmJsNodeTest :parser:wasmWasiWasmtimeTest` on Apple Silicon using the same staged version as below.

[Follow the 1.x to 2.0 migration guide](../../docs/2.0/migration.md). The JVM tests execute a script against the local fixture with HtmlUnit and the bundled DOM renderer.

This standalone project uses `it.skrape:skrapeit` in `commonMain` for parsing and HTTP calls.
The main artifact pulls in `skrapeit-fetcher-base` and `skrapeit-fetcher-async`.
[PublishedDomTest](src/commonTest/kotlin/it/skrape/consumer/PublishedDomTest.kt) uses
the optional DOM backend with an injected renderer and transport on all targets.
The common tests also add `it.skrape:skrapeit-assertions-kotlinx-html` for the HTML matchers
and `it.skrape:skrapeit-browser-remote` for the remote browser tests. The tests use a local HTTP server.

The browser fetches [a local page](src/jsTest/resources/same-origin.html) from Karma's own
origin and makes separate CORS requests to the fixture on port 18765. CI checks the minimum
test count and required cases for each runtime. When renaming a required test, update
[ConsumerResults.kt](../../tools/verification/src/main/kotlin/it/skrape/verification/ConsumerResults.kt)
with the new class and method name.

The fixture doubles as an authenticated HTTP proxy for `http://origin.test/page`.
JVM and Android exercise the published proxy DSL, including a password with URL delimiters.
The JVM also renders through HtmlUnit and reads the title with `extract { titleText }`. JS and iOS verify that the default HTTP fetcher
rejects a request proxy. Every target tests both ordinary remote jobs and jobs with a
server-side [proxy profile](../../browser/remote/README.md#proxy-profiles).

The [file transfer example](src/jvmTest/kotlin/it/skrape/consumer/PublishedBrowserFilesTest.kt)
compiles named upload and receipt arguments against the staged JVM CDP adapter.
It checks that unsupported engines reject the operation before launch.

The [article example](src/commonMain/kotlin/it/skrape/consumer/PublishedLibrary.kt) returns an
immutable value from `extract(readArticle)`. The test requests `/article` with an author, `/anonymous`
without an author and `/page` without a required heading. Each extraction makes one HTTP call.

The [extractor example](src/commonTest/kotlin/it/skrape/consumer/PublishedLibraryTest.kt)
applies one mapping to a local document with `page.extract(readArticle)`, to a GET with
`skrape(url, readArticle)` and to a configured request with `extract(readArticle)`. It also checks
relative links after redirects. See the [extractor guide](../../docs/2.0/extractors.md) for the same API with nested models.

The [JVM control example](src/jvmTest/kotlin/it/skrape/consumer/PublishedBrowserControlsTest.kt)
uses named arguments for select, check, uncheck, scroll and hover. It verifies
support for the entire plan on direct Chromium CDP and early rejection on
Blood, the bundled DOM renderer and Remote v3.

The [browser example](src/commonTest/kotlin/it/skrape/consumer/PublishedRemoteTest.kt)
reuses one render for `response` and `extract`. The same extractor works without HTTP metadata.
It combines `withClass("page", "title")` and two `withAttribute` filters.

The [Blood Browser example](src/bloodTest/kotlin/it/skrape/consumer/PublishedBloodTest.kt)
adds `it.skrape:skrapeit-browser-blood` to JVM tests in snapshots only. It checks
a supplied path and an empty offline cache without downloading or launching an engine.

The [Markdown example](src/markdownTest/kotlin/it/skrape/consumer/PublishedMarkdownTest.kt)
opts into `it.skrape:skrapeit-markdown` in `commonTest` for snapshots only. It parses saved HTML once,
selects an article and uses the same element for `extract(readArticle)` and `toMarkdown()`.
The optional module exposes the parser on all 17 targets. The aggregate and the
standalone parser consumer remain independent of Markdown.

The [parser example](src/commonTest/kotlin/it/skrape/consumer/PublishedLibraryTest.kt) mixes
required and optional selections, checks for an absent error message and compares all link
and image occurrences with distinct pairs.

The [JSON-LD example](src/commonTest/kotlin/it/skrape/consumer/PublishedJsonLdTest.kt)
compares the selected SKU's visible price with structured offers, keeps rejected scripts
and reports conflicting prices. Only the example adds `kotlinx-serialization-json`.
The standalone parser test reads the same kind of script without a JSON dependency.

The [timetable](parser/src/commonTest/kotlin/it/skrape/consumer/PublishedTimetableTest.kt)
uses only the standalone parser. A line spans two departures within one row group.
The next group starts a new line. A missing platform stays unknown.

The [JVM offer workflow](src/jvmTest/kotlin/it/skrape/consumer/PublishedOfferWorkflowTest.kt)
reads a saved offer, clicks once with the bundled renderer and checks the new SKU
and price. It records the variant's public page and script with an in-memory
transport. Offline replay checks the same values with live requests disabled.
The test checks every GET and renderer invocation.

The [import test](src/commonTest/kotlin/it/skrape/consumer/PublishedImportsTest.kt) compiles the
default and explicit fetcher overloads with both wildcard imports. CI also runs
[ParseTitle.java](maven/ParseTitle.java) twice on Java 17, once with `skrapeit-jvm` and once with
only `skrapeit-html-parser-jvm`. The latter classpath must be free of fetchers and Ktor.
For snapshots, [BloodPreview.java](maven/BloodPreview.java) checks both JVM constructors
using just the staged Blood adapter and its transitive dependencies.

[ReturnValues.kt](ReturnValues.kt) is a separate compiler fixture. The checker compiles it against
the staged JVM artifact and verifies the exact calls that should warn. Ordinary assignments,
assertions and presence checks must stay free of unused-result warnings.

On an Apple Silicon Mac with JDK 17, JDK 25, Xcode with an iOS simulator runtime, Android SDK 37 and Chrome, run these commands from the repository root:

```sh
./gradlew -p browser/dom/worker bundleWorkers
./gradlew publishToMavenLocal -Dmaven.repo.local="$PWD/build/maven-smoke-test"
./gradlew :verification:verifyPublication :verification:verifyReturnValues
./gradlew :verification:run
```

Keep the Gradle fixture task running while testing. Stop it with Ctrl+C afterward.
In another terminal, run the consumer tasks from the repository root.

```sh
./gradlew -p examples/published-kmp jvmTest testAndroidHostTest \
  linkDebugFrameworkIosArm64 iosSimulatorArm64Test jsNodeTest jsBrowserTest
```

Set `ANDROID_HOME`, `DEVELOPER_DIR` or `CHROME_BIN` if those tools are in non-default locations. Use `-PskrapeitRepository=/path/to/repository` and `-PskrapeitVersion=your-version` to test a different build with extractors. The Android emulator runs the [Android example](../android) against the same staged artifacts in CI.

## Native HTTP and online domBrowser

Use the [separate release rehearsal](../../docs/decisions/0008-native-online.md)
to run the [standalone consumer](online) outside the checkout with an explicit
staged version. Its JVM and Native programs share the same source, fixture and
CLI recipe comparison. The normal consumer keeps the 2.0 target matrix.
