# skrape{it} HTML Parser

**Parse HTML and XML, recover broken markup and query the result with CSS. One Kotlin API, 17 targets, zero third-party runtime dependencies.**

Use the parser wherever you already have the page as a string. It needs no HTTP client, browser, JavaScript engine or platform DOM. The parser core uses the Kotlin standard library. The published module also brings in our tiny `skrapeit-dsl` artifact for shared annotations and exception types.

[Read a cinema listing](../docs/2.0/basics.md) · [Monitor a price](../docs/2.0/recipes/prices.md) · [How the parser fits in](../docs/2.0/architecture.md)

On the [pinned conformance suite](../tools/parser-conformance/README.md), the parser matched all 7,046 tokenizer cases and all 1,959 static trees. The [JVM measurements](#measurements) cover ten saved pages and exclude CSS selection and extraction.

## Use it on its own

Add [Maven Central](../docs/2.0/install.md). For HTTP responses and assertions, the [main library](../docs/2.0/fetch.md) includes this parser.

```kotlin
// In commonMain.dependencies or a Kotlin/JVM dependencies block
implementation("it.skrape:skrapeit-html-parser:2.0.0-rc.3")
```

Maven users on the JVM can depend on `it.skrape:skrapeit-html-parser-jvm`. See the [independent consumer](../examples/published-kmp/parser) for a build without the aggregate scraping library.

```kotlin
import it.skrape.core.htmlDocument
import it.skrape.core.xmlDocument

val html = """<a href="/releases/2">Release notes</a>"""
val releases = htmlDocument(html, baseUri = "https://project.example/") {
    "a[href]" { each { text to absoluteUrl("href") } }
}
check(releases.single() == ("Release notes" to "https://project.example/releases/2"))

val versions = xmlDocument("<Feed><Release version='2'/></Feed>") {
    "Release" { each { attribute("version") } }
}
check(versions.single() == "2")
```

The caller handles transport and character decoding. Neither entry point fetches subresources or executes scripts. Use [the browser integrations](../docs/2.0/browser.md) for pages that need JavaScript. For an existing application, review [the migration notes](../docs/2.0/migration.md#html-recovery-and-xml-character-conversion) before comparing output.

## Platforms

| Runtime | Gradle targets |
|---|---|
| JVM 17+ and Android API 26+ | `jvm`, `android` |
| JavaScript in browsers and Node | `js` |
| WebAssembly | `wasmJs`, `wasmWasi` |
| Linux and Windows | `linuxX64`, `linuxArm64`, `mingwX64` |
| macOS | `macosArm64` |
| iOS and iPadOS | `iosArm64`, `iosSimulatorArm64`, `iosX64` |
| tvOS | `tvosArm64`, `tvosSimulatorArm64` |
| watchOS | `watchosArm64`, `watchosDeviceArm64`, `watchosSimulatorArm64` |

The parser and DSL publish all 17 variants. The combined library, HTTP and browser modules have [their own platform matrix](../docs/decisions/0001-kmp-first-release.md). These are the non-deprecated targets selected for Kotlin 2.5.0. [Kotlin/Native target support](https://kotlinlang.org/docs/native-target-support.html) varies by host.

The [publication check](../tools/verification/src/main/kotlin/it/skrape/verification/Publication.kt) inspects Gradle metadata, POMs, compiled archives and sources. The standalone consumer compiles the same Kotlin code against each published variant. Runtime tests depend on the host. The local matrix for this change ran JVM 17 and 25, Android host tests, iOS ARM64 simulator, macOS ARM64, Kotlin/JS in Node and Chrome, and both Wasm targets. Compilation alone does not establish device behavior.

## HTML conformance

The [HTML parsing algorithm](https://html.spec.whatwg.org/multipage/parsing.html) defines how to recover from malformed markup. Recovery changes what a scraper sees. Here the loose text ends up before the table and the missing row group is inserted automatically.

```kotlin
import it.skrape.core.htmlDocument

val doc = htmlDocument("<table>loose<tr><td>cell")
check(doc.findFirst("table").text == "cell")
check(doc.findFirst("tbody > tr > td").text == "cell")
```

| Implementation | HTML tokenizer | Static WPT trees |
|---|---:|---:|
| **skrape{it}** | **7,046 / 7,046** | **1,959 / 1,959** |
| Chromium 159 in Ardia | — | 1,942 / 1,959 |
| parse5 8.0.1 | — | 1,828 / 1,959 |
| jsoup 1.23.2 | — | 1,487 / 1,959 |
| Ksoup 0.2.6 | 6,339 / 7,046 | 1,431 / 1,959 |

The dash means unmeasured. These are matches to the expected output for [14 tokenizer and 62 WPT files](../tools/parser-conformance/suites.tsv). All 1,753 documents and 206 fragments were parsed with scripting disabled. Chromium used `DOMParser` and `innerHTML`. The 17 additional matches on this corpus do **not** establish overall superiority to Chromium. The fixtures were available during development. DOM adapters and differences in template representation affect scores. Treating ordinary jsoup template children as a separate fragment during comparison raises its count to 1,591.

- The JVM conformance runner compares namespaces, attributes, normalized adjacent text and template fragments before exposing template contents to scraper selectors. It also checks tokenizer error lists and 342 explicit WPT diagnostics in 301 tests. Legacy free-form error descriptions are outside that check.
- With the internal scripting flag set, 1,939 more tree checks pass without executing scripts. Six cases require a separate Node test host for reviewed fixtures. The internal callback can mutate the tree and insert markup. It is not a general JavaScript runtime.
- An additional browser comparison still has a known difference for nested forms in a template. A passing suite is neither a guarantee for every document nor an HTML validator.
- `htmlDocumentWithXmlCharacters` optionally adapts text, attributes and comments to XML character constraints. It does not validate XML names or produce a complete XML Infoset. The HTML suites do not cover the separate XML reader or all CSS behavior.

## Measurements

For selector costs on already parsed lists, see the [positional query benchmark](measurements/README.md#positional-queries).

The ten [checksummed snapshots](measurements/pages.tsv) contained 81,380,163 bytes, 1,295,694 elements and 399,034 links. The direct JVM comparison builds a document from a decoded string. It stops before the scraper exposes template contents to selectors. Network, CSS selection, rendering and script execution are outside this measurement.

| Direct parser | Parse time | Bytes allocated | Retained DOM |
|---|---:|---:|---:|
| **skrape{it}** | **389.27 ms** | **316.51 MiB** | **270.59 MiB** |
| jsoup 1.23.2 | 392.07 ms | 387.13 MiB | 346.85 MiB |
| Ksoup 0.2.6 | 494.49 ms | 620.35 MiB | 392.69 MiB |

Across these ten pages, skrape{it} took 0.7% less time than jsoup. The time difference is small relative to run-to-run variation. skrape{it} allocated 18.2% fewer bytes and retained 22.0% less DOM memory. The 33 MB Debian package list took 144.07 vs 142.41 ms for skrape{it} and jsoup respectively. On *War and Peace*, skrape{it} allocated **30.6% more** memory (22.87 vs 17.51 MiB). Its retained DOM was 8.7% smaller there.

[Per-page results](measurements/results.csv) · [Raw JVM measurements](measurements/jvm.csv) · [Run the benchmark](measurements/README.md)

Measured on 18 December 2026 using parser revision `827bed7f` on Apple Silicon, JDK 25, G1 and a fixed 2 GiB heap. Each parser ran in three fresh JVMs in rotating order with 96 warmup calls, two extra warmups per page and five to seven timing samples per page. Each column sums per-page medians across the three process medians. Allocations cover the parsing thread, including temporary objects. Retained memory estimates the additional live heap after GC with the input already loaded. Neither measures peak process memory. JVM results do not predict performance on other targets.

In a separate run before this revision, the same inputs took 2,308.75 ms in parse5 on Node 26.3.0 and 871.10 ms in a separate Chromium measurement using inert documents. Node heap and browser memory counters have different scopes, so the table compares JVM memory only.

## Implementation and attribution

The parser reads text and attributes in runs. Its small per-document cache verifies the full string on each hit. Common tokenizer transitions avoid returning to the dispatch loop after every delimiter. End tags search the stack of open elements directly. Each document is parsed sequentially because tree construction can change how the next token is read.

Formatting recovery and selected-content copying have work limits. Excessive expansion can throw `IllegalArgumentException`. Apply input limits appropriate for your own workload.

The implementation lives in `it.skrape.internal.parser`. It includes adapted code from [Ksoup 0.2.6](https://github.com/fleeksoft/ksoup/commit/1285e3aa006fc0d01427bf689e579e15b0880c1c) and its upstream project jsoup. The filtered source history retains original authors and commit references. The [MIT notices](src/commonMain/resources/META-INF/skrapeit-html-parser/THIRD-PARTY-NOTICES.txt) ship with the artifacts. No external parser is needed at runtime.

### Adapting a parser

The scraping DSL reads [DocumentParser, DomDocument and DomElement](src/commonMain/kotlin/it/skrape/internal/dom/DocumentParser.kt). The [default binding](src/commonMain/kotlin/it/skrape/internal/BuiltInParser.kt) selects the built-in engine. These contracts are internal to `:html-parser`. The built-in nodes implement the read-only views directly.

To try another engine, implement the views in an adapter and pass its `DocumentParser` to the same `html`, `htmlWithXmlCharacters` and `xml` extensions. Keep node identity stable across navigation, validate CSS before returning a lazy sequence and compare fragments in the owning engine. [DocumentParserTest](src/commonTest/kotlin/it/skrape/core/DocumentParserTest.kt) exercises the DSL with an in-memory adapter and per-test overrides. There is no global parser switch.

### Keeping the parser current

Before each release, review the [Ksoup changes since 0.2.6](https://github.com/fleeksoft/ksoup/commits) and [jsoup release notes](https://jsoup.org/news/) for relevant parser, selector and resource-limit fixes. Record the last reviewed upstream revisions and any intentionally different behavior in the release PR. For later reviews, start from those revisions.

Reproduce each applicable issue in `commonTest`, then port the smallest portable fix. Preserve upstream attribution, link the original commit and update the bundled notices when necessary. Run `./gradlew check checkKotlinAbi :html-parser:parserConformance` and the [published consumer checks](../examples/published-kmp/README.md). Update pinned test inputs in a separate reviewed change so the implementation and expected output can be compared independently.
