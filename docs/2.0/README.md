# skrape{it} 2.0

Parse a string locally, fetch an HTTP response or render a page that needs JavaScript.
Start with the smallest option that gives you the content you need.

[Moving from 1.x](migration.md) · [2.0.0 release notes](../releases/2.0.0.md) · [1.x archive](https://github.com/skrapeit/skrapeit-docs)

## Map HTML to Kotlin objects

[Build a bookshop catalogue](extractors.md) with nested CSS
and HTML tag selectors. Start with `"h1" { text }`, collect cards with `each { … }`,
then reuse a mapping with `each(book)`. The guide compares inline and named extractors,
shows when to require a field or accept a missing value, and turns the result into JSON.
Apply the same mapping with `page.extract(bookshop)` on a document or `extract(bookshop)`
inside a configured HTTP or browser request. See [Switch to extract](migration.md#switch-to-extract) for imports
and examples.

To route a request through a local or commercial gateway, see
[request proxies](../../README.md#request-proxies) and the [support matrix](../decisions/0003-request-proxies.md#backend-support).

## Install

Use [`2.0.0-rc.2`](https://central.sonatype.com/artifact/it.skrape/skrapeit/2.0.0-rc.2)
from Maven Central for all modules. This is the second 2.0 release candidate.
The [installation guide](../../README.md#installation) covers Gradle and Maven.

| Project | Dependency |
| --- | --- |
| Gradle, including KMP `commonMain.dependencies` | `implementation("it.skrape:skrapeit:2.0.0-rc.2")` |
| Maven on the JVM | `it.skrape:skrapeit-jvm:2.0.0-rc.2` ([POM example](../../README.md#installation)) |
| HTML and XML without HTTP | `it.skrape:skrapeit-html-parser:2.0.0-rc.2` for Gradle, `it.skrape:skrapeit-html-parser-jvm:2.0.0-rc.2` for Maven |

The [standalone parser on the development branch](../../html-parser/README.md) adds Native and WebAssembly targets for parsing strings independently of HTTP. These additions require a build containing that change.

The tested Kotlin compiler is 2.5.0. Target JDK 17+, Android API 26+, iOS arm64 devices or
Apple Silicon simulators, or Kotlin/JS on Node.js and in browsers. Browser requests follow
CORS, header and cookie rules. For iOS, Node.js and browsers the project tests these targets
without promising a minimum runtime version. See the [target matrix](../decisions/0001-kmp-first-release.md).

## Run the JVM quickstart

Use Gradle 9.9.4 and JDK 17. Copy these three files into an empty directory, preserving the paths.

- [settings.gradle.kts](quickstart/settings.gradle.kts)
- [build.gradle.kts](quickstart/build.gradle.kts)
- [src/main/kotlin/Main.kt](quickstart/src/main/kotlin/Main.kt)

```sh
gradle run
gradle run --args=https://example.org/
```

The first command parses local HTML, checks the heading with `toBe` and prints
`News by Anonymous` and `/news`. The second also fetches the given URL and prints its title.
To test a [locally staged build](../../examples/README.md#test-a-local-publication), pass its
repository path and version to Gradle. CI runs the same files against a local HTTP fixture.

```sh
gradle run -PskrapeitRepository=/absolute/path/to/repo -PskrapeitVersion=2.0.0-SNAPSHOT
```

## Extract data

- Use [`findFirst` or `findSingle`](../../README.md#required-and-optional-elements) when a missing
  element is an error. For an optional field, `findFirstOrNull(".author")?.text` returns
  `null` on a miss. `findAll` returns an empty list. A missing attribute is `null`, an empty one is `""`.
- [`links` and `images`](../../README.md#links-and-images) keep every occurrence. Use `links.distinct()`
  and `images.distinct()` for the first occurrence of each text/URL or alt-text/URL pair. Two
  links called “Read” can lead to different articles. Relative URLs stay relative.
- [Assert optional content](../../README.md#assertions-on-optional-content) with `toBePresent`
  and `toBeNotPresent`. The main dependency includes `skrapeit-assertions`. Add
  [`skrapeit-assertions-kotlinx-html`](../../README.md#match-markup-with-kotlinxhtml) to compare markup.
- [`skrape { … }`](../../README.md#fetch-and-extract) suspends. Return an immutable value
  from `response { htmlDocument { … } }` to extract several fields from a single request.
  On the JVM, `skrapeBlocking` bridges blocking callers. Set a [timeout](../../README.md#request-timeouts)
  on the request. HTTP error statuses are responses. [Transport failures](../../README.md#handling-failures)
  throw exceptions. Allow coroutine cancellation to propagate.

## Choose optional modules

The main artifact includes `skrapeit-fetcher-base` for custom fetchers and
`skrapeit-fetcher-async` for HTTP. HTTP alone does not execute page scripts.
Use the same group and version for additional modules.

| Use case | Artifact or guide |
| --- | --- |
| JVM rendering | [DOM](../../browser/dom/README.md), [HtmlUnit](../../README.md#htmlunit), [Playwright](../../browser/playwright/README.md), [CDP](../../browser/cdp/README.md), [Lightpanda](../../browser/lightpanda/README.md) or [Moli](../../browser/moli/README.md) under `skrapeit-browser-*` |
| Android or iOS system browser | [`skrapeit-browser-webview`](../../browser/webview/README.md) |
| Renderer running on another host | [`skrapeit-browser-remote`](../../browser/remote/README.md) |
| JVM framework tests | [`skrapeit-extension-ktor` or `skrapeit-extension-mock-mvc`](../../README.md#jvm-test-integrations) |

Prefer HTTP for data already in the response. For JavaScript on the JVM, see the
[engine selection guide](../../README.md#browser-rendering-on-jvm).
Check [`capabilities(steps)`](../../README.md#choose-a-browser-before-rendering) before choosing
an engine. Moli accepts at most one CSS wait. WebViews do not support key presses. A rendered
page may have no matching HTTP response. Use `render` for its HTML and URL. The fetcher
adapter requires a status and can throw `NavigationUnavailable`.
