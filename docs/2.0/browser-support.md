# Browser and extraction support matrix

For a saved timetable, start with the parser. For a variant whose price changes
after a click, choose an engine that can confirm the new value. For a receipt,
decide **before submitting** whether you need HTML, a download or a visual copy.

[Extraction](#extract-without-a-browser) · [Engines](#choose-an-engine) · [Actions and output](#check-the-whole-operation) · [Resources and replay](#control-resources-and-replay) · [Upgrade checks](#check-an-upgrade)

**Verified development build [`9118c77e`](https://github.com/skrapeit/skrape.it/commit/9118c77ed0b1bab7620b3dbffbf3ff43eaa13a3e) · 30 December 2026 · [issue #473](https://github.com/skrapeit/skrape.it/issues/473)**
The [installation guide](install.md) lists the released modules. For features
added after rc.3, use a [matching set of staged artifacts](install.md#test-a-local-candidate).

- **Supported** describes the documented contract at the reviewed revision.
- **Preview** requires an explicit choice and the host or experiment listed.
- **Deferred** means the combination has no qualified path.

The linked checks cover particular builds and hosts. A passing check alone
does not establish release availability on another platform.

## Extract without a browser

Use group `it.skrape` and the same version for all modules.
`skrapeit-html-parser` accepts saved HTML on [17 targets](../../html-parser/README.md#platforms).
For HTTP, `skrapeit` includes parsing and fetching on Java 17+, Android API 26+,
iOS ARM64 (device and simulator) and JS (Node and browsers).
Check the returned document before adding an engine. A second fetch can return
different data.

| Need | Smallest module and status | What to check | Caller choice on failure |
| --- | --- | --- | --- |
| Saved fields | `skrapeit-html-parser` · Supported | [Select once](extractors.md#develop-against-saved-html) and reuse the parsed document. | Handle a missing or ambiguous field explicitly. |
| Canonical URL and previews | Same parser · Preview [#478] | [`pageMetadata`](extractors.md#read-a-link-preview) retains competing declarations and resolves relative links without loading them. | Inspect the candidates and validate a destination before fetching it. |
| Product offers | Same parser · Preview [#496] | [`jsonLdBlocks`](extractors.md#inspect-json-ld-offers) keeps individual scripts. Supply a bounded decoder and match the selected SKU. | Keep rejected blocks and compare with the visible price. Treat a conflict as unresolved. |
| Timetable | Same parser · Preview [#491] | [`tableGrid`](extractors.md#map-a-timetable-with-merged-cells) respects row groups. Empty positions contain `""`. | Choose a column by index for duplicate headings. Preserve a missing platform as unknown. |
| Main article | Same parser · Preview [#501] | [`mainContent`](extractors.md#choose-the-main-article) reports ambiguity. A supplied selector must match exactly one descendant. | Inspect candidates or choose a more specific selector. |
| Markdown | [`skrapeit-markdown`](markdown.md) · Preview [#495] | Includes the parser on the same targets. Convert the selected subtree without fetching links or images. | Keep the selected text or HTML if formatting loses a required field. |

The parser and Markdown tests cover JVM, Android host tests, iOS Simulator,
macOS ARM64, Node, Chrome, WasmJS and WASI on the linked builds. Compiling a
target alone gives no runtime evidence. For changing JVM HTTP deadlines, see
the [bounded thread test][#476] on Linux ARM64 with Temurin 21.

## Choose an engine

For browser extraction, one Gradle dependency is enough. Each adapter includes
the browser API and parser. Append the adapter name to `it.skrape:skrapeit-browser-`,
for example `it.skrape:skrapeit-browser-dom`. [Maven](install.md#maven)
adds `-jvm` only to multiplatform artifacts. JVM adapters require
Java 17 or newer. The five basic actions are CSS wait, fill, click, Enter and
JavaScript with a discarded result. **Conditional** means a render can return
HTML without a matching document response. A History API change is one example.
Check `snapshot.navigation` before using status, headers or cookies.
[`asFetcher()`](browser.md#choose-a-browser-before-rendering) requires a status
and a response URL matching the final page URL, ignoring fragments. If the
response URL is missing, it compares the requested URL with the final URL.
Conversion can fail after a click.

| Adapter and status | Host and evidence | Actions, navigation and isolation | Caller choice |
| --- | --- | --- | --- |
| [`dom`](../../browser/dom/README.md#supported-hosts) · Supported | Bundled QuickJS-NG 0.18.0 on glibc Linux x64 and ARM64 with seccomp thread synchronization, or macOS 14+ ARM64 with `sandbox-exec` | Five actions, conditional metadata. One isolated worker per document. The host performs network I/O. Use a writable `java.io.tmpdir` that permits execution. | Supply a renderer and transport on other KMP targets or choose Remote. For browser layout use Chromium. |
| [`cdp`](../../browser/cdp/README.md) · Supported | Supplied Chromium Headless Shell 160.0.8195.19 on macOS ARM64, JDK 17 [#477] [#502] | Five actions, conditional metadata. Fresh profile and private pipe per render. Selectors can reach open shadow roots. HTML contains the light DOM. | Provision the native libraries first. For managed Chromium choose Playwright before launch. |
| [`cdp` with Blood](../../browser/cdp/README.md#try-a-supplied-blood-browser-executable) · Preview [#500] | `CdpBackend.blood(path)`, Blood 0.1.12, glibc Linux ARM64, Temurin 21. Other hosts unverified. | Five actions, conditional metadata. Isolate the executable externally. HTTP proxies with authentication passed. SOCKS5 and custom CONNECT headers are rejected. | Check the binary digest and host yourself or choose Chromium. Blood through Playwright 1.65.2 failed proxy authentication with a custom header. |
| [`blood` (managed)](../../browser/blood/README.md#verified-host-and-actions) · Preview [#510] | 0.1.12 on Linux ARM64, Temurin 21. Verify ARMv8.2 dot-product support, glibc 2.28+, `/bin/sh` and `libatomic.so.1`. Allow about 25 MB per render in executable temporary storage. | Ordinary browser requests only. Isolate Blood externally. Offline mode governs installation only. A damaged cache fails before launch. | Repair the cache first. Use `CdpBackend.blood(path)` for text, attribute and count conditions or PNG/PDF. |
| [`remote`](../../browser/remote/README.md#proxy-profiles) · Supported | JVM, Android, iOS and JS clients, JVM server. [Staged clients][#522] | v1 for ordinary calls, v2 for named proxy profiles. The client reports unknown action and navigation support. The server engine determines capabilities and isolation. | Check the endpoint contract. Server work may continue after cancellation. Check with the server before resubmitting. |

The [JVM DOM layout, visual preview and animation APIs](../../browser/dom/reference.md#experimental-jvm-apis)
are **previews**. Prefer the stable HTML snapshot or trace for extraction.
Choose direct Chromium for a browser screenshot.

### Other adapters

The [earlier fixture results](../../examples/browser-poc/README.md#observed-results)
identify the tested binaries. A dependency update needs its own checks.

| Supported adapter | Documented behavior | Evidence and limits | Caller choice |
| --- | --- | --- | --- |
| [`playwright`](../../browser/playwright/README.md#rendering-contract) | Five actions, conditional metadata, separate Chromium process and context | 1.65.2 passed five desktop cases on macOS ARM64 with JDK 17. CI checks the [Linux container through Remote](../../examples/playwright-jvm/README.md). The driver failed on a minimal Ubuntu ARM64 JRE 21 image. | Provision the complete runtime. A bare Chromium 159 shell also lacked native libraries on that image. |
| [`htmlunit`](../../browser/htmlunit/README.md) | Five actions, conditional metadata, in-process web client | [5.9.0](../../gradle/libs.versions.toml) has a [staged proxy test](../../examples/published-kmp/src/jvmTest/kotlin/it/skrape/consumer/PublishedBrowserTest.kt). The delayed module miss was on 2.63.0. | Test the required module on your version or choose Chromium. |
| [`lightpanda`](../../browser/lightpanda/README.md#render-lifecycle) | Separate process. Render or one CSS wait guarantees metadata. Interactive mode provides all five actions without metadata. | 1.0.8 targets glibc Linux and macOS x64/ARM64. [Both proxy modes](../../browser/lightpanda/README.md#proxy-support) passed on macOS ARM64. Five desktop cases passed on 1.0.7 on macOS and Ubuntu ARM64. | Use the simple mode if status is essential, or select a different engine. |
| [`moli`](../../browser/moli/README.md#render-lifecycle) | Separate process. Render or one CSS wait, guaranteed metadata | v1.1.31. CI checks archive selection on six OS and CPU combinations. Runtime checks cover Linux and Windows x64 and macOS ARM64. | Choose an interactive engine before a form flow. |
| [`webview`](../../browser/webview/README.md) | Device view per render. No Enter. Android shares app storage. HTTP errors on the main document can provide metadata. WKWebView uses transient storage and needs a matching response. | WebView 128 on Android API 36 ARM64 and WKWebView in a UIKit app on the iOS 18.3 ARM64 simulator. An earlier standalone iOS test timed out. | Both reject proxies, proxy profiles and custom headers. Choose Remote for a server-side proxy. |

The [desktop Native preview](../decisions/0008-native-online.md) needs a
[matching companion worker and digest](../decisions/0007-native-dom-worker.md#packaging-and-isolation)
on macOS ARM64 or glibc 2.34+ Linux x64/ARM64. Its separate local build
supports offline sessions and an online factory with caller-controlled I/O.
The [portable source preview](../../browser/dom/portable/README.md)
runs trusted inline scripts in a fresh in-process realm without OS isolation
or external loads. Prefer the isolated JVM worker for untrusted scripts.
[GeckoView](../../examples/browser-poc/README.md#backend-differences) remains a
deferred experiment. The strict CSP fixture blocked evaluation. Use the
Android WebView adapter if its contract suffices.

## Check the whole operation

Each row here is a **preview** on the linked revision. The Chromium reference
is Headless Shell 160.0.8195.19 on macOS ARM64. The Blood reference is the
supplied 0.1.12 binary on Linux ARM64. A result for one adapter does not
qualify another adapter using the same engine.

Check [capabilities](../decisions/0009-browser-plans.md) before the first
action. Use `plan.validateFor(backend)` to check declared operations. A legacy
backend may report unknown action support and still run ordinary steps.
Require positive support before relying on an operation. Plans allow 64
operations with one deadline. Selector syntax and page state can still fail
after an earlier action. A [deadline][#506] or cancellation cannot reverse
a submission. See the [compatibility review][#483] for existing backends.

| Required result | Where it was checked | Limits and caller choice |
| --- | --- | --- |
| New text, attribute or count [#512] | JVM DOM with `withConditions()`, direct Chromium, supplied Blood and authenticated Remote to DOM. Three fixtures × 20 rounds × four configurations passed (240 checks). | A CSS match can still show the old price. Check the SKU and amount together in the final snapshot. Only Chromium checks visibility. Visible requires CSS visibility `visible` and positive width and height. Hidden also accepts no match. |
| Select, check, uncheck, scroll or hover [#514] | Direct Chromium only | Form changes use DOM behavior. Hover uses pointer input. The first CSS match wins. Use a unique selector. Disabled controls, duplicate option values or replaced elements can fail. |
| Navigation or data response [#517] | Direct Chromium only. [Each wait](../../browser/cdp/README.md#observe-a-click) clicks once. Match the exact final main-frame URL or a new main-frame Fetch/XHR by fragment-free URL, method and status. | Omit a separate click. The event gives no headers, body or proof of causation. Navigation metadata describes the document. For just the value, choose a click and a content wait up front. |
| Script result [#516] | Direct Chromium [evaluates one expression](browser.md#read-a-javascript-value-with-its-page). The read and optional predicate each use one operation and allow 16 KiB of UTF-8 source. | JSON up to 64 KiB and 16 containers deep. Use trusted code on trusted pages. Never interpolate page data. The predicate can repeat. Prefer HTML if it already contains the value. |
| Download with optional upload [#515] | Local direct Chromium on trusted pages. [One final click](../../browser/cdp/README.md#upload-files-and-collect-one-receipt) must produce a same-origin HTTP 200 attachment via GET or multipart POST. Upload up to four files totalling 4 MiB. | Known positive length, 1 MiB default, 4 MiB maximum. No attachment redirects, proxies or custom headers. Scripts can read uploads. Reconcile a missing receipt before resubmitting. |
| HTML with PNG or PDF [#513] | Direct Chromium and supplied Blood. The fixture matched a unique page marker across a single navigation and action sequence. The adapter checks the loader, URL and HTML. | One viewport PNG or A4 print PDF up to 8 MiB. HTML and capture are consecutive, so transient changes remain possible. Never render twice for a receipt. Delete retained copies when done. |

**Remote v3** [#512] uses a [separate authenticated endpoint](../../browser/remote/README.md#wait-for-a-page-change-over-remote-v3).
A capability GET precedes at most one POST. The server rechecks the plan.
Only declared CSS waits, click, fill, Enter and supported text, attribute,
count or visibility conditions can run. Requests are limited to 64 KiB.
The endpoint rejects client scripts, proxies, proxy profiles, custom page
headers, file transfer, capture, select, check, uncheck, scroll, hover and
click observers.

An ordinary v3 renderer rejects result requests. For a value, `readResult` requires a [dedicated route](../../browser/remote/README.md#read-a-server-configured-value)
advertising `result.json@1`. Only the server supplies the expression and
optional predicate. Protect the transport and restrict redirects and
subresource requests independently of the starting URL. Select v1/v2
explicitly for legacy jobs. There is no automatic downgrade.

## Control resources and replay

| Scope and status | Evidence | Caller choice |
| --- | --- | --- |
| [Bundled DOM limits](../../browser/dom/reference.md#execution-profiles) · Supported | Standard allows 500 ms per evaluation and 64 MiB QuickJS heap per document. Extended allows 1 s and 96 MiB. Neither bounds total process memory. | Pick a profile up front. Start with the [same-origin policy](../../browser/dom/reference.md#network-and-isolation) and restrict destinations. |
| [Record](../../browser/dom/reference.md#record-a-public-fixture) · Preview [#499] | Capture bounded, explicitly approved public responses during a render. Cookies, secrets and omitted content make a recording unsuitable for replay. | Review each response and require completeness. Save inert HTML for extraction-only tests. |
| [Strict replay](../../browser/dom/reference.md#replay-a-trusted-fixture) · Preview [#511] | An isolated Linux ARM64 worker replayed ordered GETs with the server stopped. Passive requests only, including CSS waits. Mismatches fail without live access. | Use a complete, trusted in-memory recording from the same build with outbound traffic disabled. A digest alone establishes no trust. Never replay a submission. |
| [`withSkippedResources`](../../browser/dom/reference.md#skip-an-optional-script-or-stylesheet) on `DomBackend` · Preview [#519] | Profiling with `renderWithProfile` requires the JVM `BundledRenderer`. Measured on Linux ARM64. Skipping two decorative assets saved two requests and 65,619 bytes per load on one fixture. Skipping the required script or stylesheet produced four wrong prices in four trials with no script error. | Only exact script, module and stylesheet GETs qualify. Navigation, Fetch and XHR still run. A skip makes a recording incomplete. Compare with an empty skip set before deciding. |
| Prestarted workers · Deferred [#520] | Linux and macOS ARM64. All 10,800 measured replies were correct. Throughput fell in all 32 comparisons when startup, refills and cleanup were included. | Keep one fresh worker per document on demand. No production pool. |

The [comparison harness][#479] exposed an early jQuery read and a separate
process-limit failure without container init. The [matched runs][#518] and [two more runs][#524]
used a readiness check and container isolation on Linux ARM64. Across the
reference and repeats A through F, all
[12,600 measured attempts](../../examples/browser-poc/browser-comparison.md)
met their expected outcomes, including 630 intended misses or timeouts.
The 21 first renders and 420 warmups are separate. These measurements do
not predict speed or memory savings on another workload. Chromium ran
without its own sandbox **only for fixed loopback fixtures**. Timing and
memory observations describe that setup. Correctness failures block the
run. The [Linux ARM64 timing budgets](../../examples/browser-poc/benchmark.md#check-the-linux-arm64-timing-budgets)
from [issue #453](https://github.com/skrapeit/skrape.it/issues/453) provide
advisory signals for two consecutive measurements on that host.

## Check an upgrade

### What the staged build verified

On macOS ARM64 with JDK 25, the integrated build passed `check`, `detektAll`,
`checkKotlinAbi` and parser conformance. The [consumer checks](../../examples/published-kmp/README.md)
used a fresh local repository with 116 snapshot publications (629 files).

- All 244 tests passed across the JVM, Android host tests, iOS Simulator ARM64,
  macOS ARM64, Chrome, Node, WasmJS and WASI. The iOS device framework linked.
  Device execution needs a separate check.
- The parser passed 11 more tests on each of Linux ARM64 and emulated Linux x64
  without external networking. Both runs included the saved timetable.
- Java 17 Maven consumers checked the core, parser and managed Blood dependencies.
  The JVM DOM JAR contained all three workers with matching digests.
- Separately, 110 native browser integration tests passed on macOS ARM64 with
  Java 17. On Linux ARM64 with Temurin 21, 11 managed Blood checks passed using
  the 0.1.12 archive served over loopback.

The [staged examples][#522] check the number of requests and renders.
The [offer example](../../examples/published-kmp/src/jvmTest/kotlin/it/skrape/consumer/PublishedOfferWorkflowTest.kt) reads saved HTML,
counts one click and records the public variant page separately. Three GETs
load the original, variant and script. Offline replay verifies the same SKU
and price. If a click leaves no independent public URL, parse the returned
HTML instead. The [timetable](../../examples/published-kmp/parser/src/commonTest/kotlin/it/skrape/consumer/PublishedTimetableTest.kt) needs only the parser.

### Upgrade and restore

Keep the client, server and worker compatible when moving between builds.

- A v1/v2 renderer can now reject an unknown action or key with [HTTP 422](../../browser/remote/README.md)
  and its zero-based index. Older servers may return HTTP 400.
- Keep the JVM DOM artifact and its bundled workers together. The
  [worker](../../browser/dom/worker/README.md) keeps the `skrape-dom/1` handshake.
  Only `--profile` adds a bounded timing field to the successful reply.

1. Keep the old binaries, worker digests and endpoint. Run [ABI and consumer checks](../../CONTRIBUTE.md#reviewing-public-api-changes)
   and rebuild named calls and exhaustive expressions against the candidate.
2. Run old bytecode in a fresh JVM against both sets. The Java 17 rehearsal
   used the rc.2 tag for Remote v1/v2 and [an earlier DOM build](https://github.com/skrapeit/skrape.it/commit/87521fad3802313178eacb4aaa5c317b4e5798f1).
   Twelve Remote POSTs produced twelve renders. A v3 lookup against rc.2
   stopped at HTTP 405 with zero submissions. On the v3 endpoint, one
   capability check and one POST produced one DOM fetch and one click.
3. Restore the full dependency set and matching workers together. Move clients
   back before retiring the new route. Resolve uncertain submissions before
   resuming work. See the [migration guide](migration.md#rehearse-a-browser-upgrade) and [1.x archive](https://github.com/skrapeit/skrapeit-docs).

Before promoting a preview, repeat the checks on its release build and each
claimed host. Each milestone can ship independently. The [release checklist](https://github.com/skrapeit/skrape.it/issues/394)
stays independent of this review.

[#476]: https://github.com/skrapeit/skrape.it/pull/476
[#477]: https://github.com/skrapeit/skrape.it/pull/477
[#478]: https://github.com/skrapeit/skrape.it/pull/478
[#479]: https://github.com/skrapeit/skrape.it/pull/479
[#483]: https://github.com/skrapeit/skrape.it/pull/483
[#491]: https://github.com/skrapeit/skrape.it/pull/491
[#495]: https://github.com/skrapeit/skrape.it/pull/495
[#496]: https://github.com/skrapeit/skrape.it/pull/496
[#499]: https://github.com/skrapeit/skrape.it/pull/499
[#500]: https://github.com/skrapeit/skrape.it/pull/500
[#501]: https://github.com/skrapeit/skrape.it/pull/501
[#502]: https://github.com/skrapeit/skrape.it/pull/502
[#506]: https://github.com/skrapeit/skrape.it/pull/506
[#510]: https://github.com/skrapeit/skrape.it/pull/510
[#511]: https://github.com/skrapeit/skrape.it/pull/511
[#512]: https://github.com/skrapeit/skrape.it/pull/512
[#513]: https://github.com/skrapeit/skrape.it/pull/513
[#514]: https://github.com/skrapeit/skrape.it/pull/514
[#515]: https://github.com/skrapeit/skrape.it/pull/515
[#516]: https://github.com/skrapeit/skrape.it/pull/516
[#517]: https://github.com/skrapeit/skrape.it/pull/517
[#518]: https://github.com/skrapeit/skrape.it/pull/518
[#519]: https://github.com/skrapeit/skrape.it/pull/519
[#520]: https://github.com/skrapeit/skrape.it/pull/520
[#522]: https://github.com/skrapeit/skrape.it/pull/522
[#524]: https://github.com/skrapeit/skrape.it/pull/524
