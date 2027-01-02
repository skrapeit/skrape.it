# skrape{it} Browser reference

Use this reference to check supported page APIs, network access and limits.
For a first interaction, start with the [offline click example](../../docs/2.0/recipes/javascript.md).

[Get started](README.md) · [Network policies](#browser-resource-policy) · [Engine support](#what-runs) · [Build and test](#adapters-and-testing)

## How a document runs

`domBrowser()` runs locally. The JVM coordinates the request and a separate native
process executes page scripts. No browser needs to be running or listening on a port.

1. **Prepare the executable.** On first use per class loader, [BundledWorker](src/jvmMain/kotlin/it/skrape/browser/dom/BundledWorker.kt) selects the binary for the [host](README.md#supported-hosts) from the JAR, verifies its SHA-256 checksum and writes it to a private directory under `java.io.tmpdir`. The JVM schedules the files for deletion on exit.
2. **Load the page.** For a URL, the JVM uses the HTTP fetcher and coroutines. For supplied HTML, `renderHtml` runs offline.
3. **Run the scripts.** [BundledRenderer](src/jvmMain/kotlin/it/skrape/browser/dom/BundledRenderer.kt) starts a fresh, isolated child process for each document. The worker combines the skrape{it} parser, a TypeScript DOM adapter compiled to JavaScript and a C bridge to QuickJS-NG 0.18.0. It communicates with the JVM over local pipes. The JVM handles permitted network requests.
4. **Read the result.** The worker returns the updated HTML and exits. A navigation to a new document starts a new worker. Use [DomPageSession](#interact-with-an-offline-page) to keep one offline document alive across several calls.

### Execution profiles

The host selects a fixed `DomResourceProfile` for the bundled JVM renderer before loading a page.

| Profile | Time per script evaluation | QuickJS heap per document |
| --- | ---: | ---: |
| `STANDARD` (default) | 500 ms | 64 MiB |
| `EXTENDED` | 1 s | 96 MiB |

The heap limit covers QuickJS allocations. The worker also needs memory for the DOM and native code.
Both profiles share the same 500 ms allowance for host waits across module loads in a realm.
The request timeout can stop the render earlier. The renderer never retries with a larger profile.

Use `domBrowser(profile = DomResourceProfile.EXTENDED).withResourcePolicy(ResourcePolicy.BROWSER)`
to select a network policy independently. Injected JVM backends can use
`BundledRenderer(profile = DomResourceProfile.EXTENDED)`. Offline sessions and the portable renderer
keep their existing limits.

### Measure one render

The development build after 2.0.0-rc.3 adds the JVM extension
`it.skrape.browser.dom.renderWithProfile`. It returns a `DomRenderProfile`
with the [snapshot from that call](../../docs/2.0/browser.md#measure-a-render-before-skipping-resources).
It shares the bundled renderer's concurrency limit and applies the same
request timeout, policy and execution profile. A custom renderer fails
before transport. Cancellation, timeouts and failed renders propagate
without partial results. A successful snapshot can still have `scriptErrors`.
The metrics contain counts and durations. Handle the snapshot itself as sensitive data.

| Field | What it measures across a render |
| --- | --- |
| `elapsed` | Host wall time from starting the render through the final result, including waiting for worker slots. |
| `transport` and `requests` | Time in the configured transport and number of calls, including preflights and redirects. |
| `requestBodyBytes` and `responseBodyBytes` | Body bytes at the adapter boundary. Text counts as UTF-8. Headers and compression on the wire are excluded. |
| `snapshotBytes` | UTF-8 length of the final HTML. |
| `documents` and `launch` | Workers started and time through their isolation handshakes, including first extraction of the executable. A non-HTML response can skip the worker. |
| `initialization`, `parsing`, `scripting`, `serialization` | Separate [worker intervals](worker/README.md) for engine and page setup, parsing, script execution and building the snapshot. |
| `parentWait` | Worker time exchanging messages with the host. This can overlap transport. |

Use `elapsed` for end-to-end comparisons. Adding stage times can count
network waits twice and omit scheduling and cleanup. The
[offline harness](../../examples/browser-poc/dom-profile.md) also samples
process memory on Linux. Ordinary `render` calls request no timing data.

### Skip an optional script or stylesheet

`withSkippedResources(urls)` returns a backend with a copy of the supplied set.
It replaces the previous selection. Use up to 32 absolute HTTP(S) URLs,
each at most 2 KiB in UTF-8, without user information or a fragment.
Match the exact outgoing URL including its query. Only GETs for embedded
scripts, modules and stylesheets can be skipped. Document navigation,
Fetch and XHR keep working even if they use the same URL.

The existing URL, origin, credential and proxy checks still run on each hop.
The selection grants no new access. A skipped redirect target prevents
that request only. Earlier hops still count towards traffic and may have
set cookies. A skipped hop consumes a session request slot but never reaches
the transport. Skipping makes a recording incomplete and conflicting replay
entries are rejected. Always check the fields you need, even if scripts
reported no errors. Pass `emptySet()` or reuse the original backend to restore loading.

### What does rendering mean here?

For `document.querySelector("h1").textContent = "Hello"`, QuickJS executes the
JavaScript. [The DOM adapter](worker/web/dom.ts) turns the selector into a
host call and keeps one JavaScript object per node. [Kotlin](worker/src/commonMain/kotlin/DomBridge.kt)
finds the element in the parser tree and changes its text. A scraper reads the
updated document. No window or screenshot is required.

The native worker links the SDK distributed by `quickjs-ng-kt`. The separate
[portable renderer](portable) calls the Kotlin API directly for trusted offline
fixtures. Both need an implementation of the web APIs used by page scripts.
The isolated renderer also supplies limited geometry for scripts that decide
what to load based on visibility. Painting a whole page remains a separate job.

## Interact with an offline page

On the JVM, keep one document open with `DomPageSession`.
The worker parses the document once and runs load events once. Later snapshots
share JavaScript closures, DOM nodes and canvas state. Only new actions run.

```kotlin
import it.skrape.browser.dom.DomPageSession

suspend fun clickTwice(): String {
    val html = """
        <button id="add">Add</button><output></output>
        <script>
          let count = 0
          document.querySelector('#add').onclick = () => {
            document.querySelector('output').textContent = String(++count)
          }
        </script>
    """.trimIndent()
    return DomPageSession(html).use { page ->
        page.snapshot { click("#add") }
        page.snapshot { click("#add") }.html // <output>2</output>
    }
}
```

The optional base URL determines the document origin. External resources and
cookies are unavailable. A full navigation returns a destination and ends the
session without fetching it. Validate that destination against your own policy.
An explicit action failure, a timeout or cancellation during an exchange closes
the worker. Earlier page script errors remain in `scriptErrors`.

Always close the session. Each session owns a separate process, so limit the
number of open sessions in your application. Calls are serialized and have a
five-second exchange deadline. Up to 64 snapshots and 64 actions share a single
document's quotas, including 7 MiB total worker output. Timers advance on actions.
A snapshot contains the entire serialized light DOM.

## Experimental JVM APIs

Ordinary `domBrowser()` calls, `renderWithTrace` and `DomPageSession(...).snapshot()`
are stable. The following APIs and their layout, preview and animation result types
may change between releases.

- `inspect` and `measureHtml` measure geometry.
- `preview` and `renderWithPreview` add styles and text runs.
- `animated` and `animationFrame` let the caller drive the clock.

Kotlin warns on use unless you add `@OptIn(ExperimentalDomBrowserApi::class)`
to the consuming declaration. If your own API exposes an experimental type,
mark that declaration with `@ExperimentalDomBrowserApi` so your callers see the warning.

### Drive an animation from a display clock

Use `DomPageSession.animated` for offline JVM previews. Start with a snapshot,
inspection or preview. Then pass elapsed milliseconds from a monotonic clock.
The worker advances timers and dispatches a single batch of animation callbacks
with a shared timestamp. Callbacks scheduled inside that batch await the next
tick. Each tick returns a small string instead of serializing the document.

```kotlin
import it.skrape.browser.dom.DomPageSession
import it.skrape.browser.dom.ExperimentalDomBrowserApi

@OptIn(ExperimentalDomBrowserApi::class)
suspend fun firstFrame(): String {
    val html = "<script>requestAnimationFrame(t => window.at = t)</script>"
    return DomPageSession.animated(html, read = "window.at").use { page ->
        page.snapshot()
        val frame = page.animationFrame(elapsedMillis = 16)
        check(!frame.pending)
        frame.result // "16"
    }
}
```

Only pass trusted code as `read`. It runs after every tick, can have side effects
and returns untrusted data. The `pending` flag includes work scheduled by `read`
and its microtasks. Pause when it is false and check again after an interaction.
Use a later snapshot for HTML or diagnostics. Navigation during a tick ends the
session with a failure. The clock accepts 0 to 1,000 ms per tick
and at most 7,200 ticks per session. A result plus its one-byte pending flag
must fit in 16 KiB of UTF-8. CPU, bridge and output quotas still apply and may
end playback sooner. Ordinary sessions retain automatic timer advancement.

### Measure an offline document

On JVM, call `page.inspect { click("#add") }` to run the next actions and read
the document and its boxes together. For a saved HTML string use
`DomPageSession.measureHtml(html)`. This static mode keeps the input string
and parses with scripting disabled in a separate worker. Neither option inserts
measurement attributes or loads resources.

```kotlin
import it.skrape.browser.dom.DomPageSession
import it.skrape.browser.dom.ExperimentalDomBrowserApi

@OptIn(ExperimentalDomBrowserApi::class)
suspend fun positions(html: String) = DomPageSession(html).use { page ->
    val frame = page.inspect()
    check(!frame.truncated)
    frame.boxes.filter { it.tag == "button" && !it.hidden }.map { it.left to it.top }
}
```

For text and style inspection, opt into `preview()` on the JVM. Existing
`snapshot()` and `inspect()` calls skip this work. The worker reads its own
DOM and computed styles without inserting attributes or modifying the page.

```kotlin
import it.skrape.browser.dom.DomPageSession
import it.skrape.browser.dom.ExperimentalDomBrowserApi

@OptIn(ExperimentalDomBrowserApi::class)
suspend fun lines(html: String) = DomPageSession(html).use { page ->
    val frame = page.preview()
    check(!frame.truncated)
    frame.textRuns.map { run ->
        val box = frame.layout.boxes[run.owner]
        Triple(run.text, frame.styles[run.owner].color, box.left)
    }
}
```

Text runs preserve source whitespace in tree order. A `br` owns its newline.
The worker exports at most 2,048 runs, 48 Ki UTF-16 code units of text and
160 Ki code units of distinct style values, each at most 256 units. Check
`truncated` before relying on completeness. Font shaping and line wrapping
belong to the caller. A trusted expression such as
`page.preview(read = "document.title")` runs as the last action. Its
synchronous string result shares the worker limits and may contain private
or page-controlled data. An expression can have side effects.

For an HTTP page, import `it.skrape.browser.dom.renderWithPreview` and call
`domBrowser().renderWithPreview(request)`. It captures the final HTML and its
live styles in the same render. After parsing, the network preview requests
up to 16 distinct regular screen stylesheet links through the normal resource
broker. In browser mode, the parser loads these sheets as it encounters them,
so subsequent scripts can read the computed style even without a preview. The bundled
renderer applies the normal URL policy and includes a sensitive network trace.
Custom renderers and final non-HTML responses are unsupported.

The first 1,024 elements matching `body, body *` appear in tree order. A parent
index belongs to one frame only. A negative parent means no measured ancestor.
Coordinates are document CSS pixels in the worker's 1280 × 720 viewport.
These estimates share the layout used by page scripts. Inline content can have
zero size, visibility ignores overlap and font metrics are approximate.
Hidden elements remain in the index. Inspect only when needed as measurements
count against the session output limits.

The document scroll offset follows `scrollTo`. Reading `scrollHeight` measures
overflow from child boxes on demand and reuses the result until layout changes.
Nested scroll containers and text wrapping are approximate. Screen media queries
and simple `::before` and `::after` declarations can influence scripts through
`getComputedStyle`. Generated content does not add nodes to the result.
For inline styles, `sheet.cssRules` returns a snapshot. `insertRule` and
`deleteRule` change the cascade independently of the serialized style text.

## What runs

* Sites see a small browser environment installed by [bootstrap.ts](worker/bootstrap.ts).
  For example, `document.getElementById("price")` asks the Kotlin parser for a node handle.
  Assigning `textContent` through that handle updates the same tree that the DSL receives
  as HTML. Reading `textContent` in a script or `DocElement.textContent` in Kotlin
  concatenates descendant text. For a line break
  between `a` and `b`, `textContent` yields `ab` while `innerText` and the
  skrape{it} parser's `wholeText` include a newline. Without executable scripts
  or actions, the worker skips JavaScript initialization.
* `document.evaluate` and `XPathEvaluator` support descendant queries such as
  `.//a[@href]`, `//input[@type='text']` and attribute name prefixes using
  `@*[starts-with(name(), 'data-')]`. Results can be iterators, snapshots or
  single nodes. The adapter conservatively invalidates iterators on DOM writes.
  Other axes, namespace resolvers and scalar results are unsupported.
* The script `URL` constructor shares relative path resolution with the parser.
  HTTP(S) hosts are lowercased and default ports are omitted. The constructor
  rejects credentials in HTTP(S) URLs and invalid port numbers. Network policy
  still applies separately to every request.
* The parser suspends for scripts, applies DOM changes and resumes at the insertion
  point. This supports nested `document.write`, external scripts and
  static and dynamic module imports. After a module redirect, relative imports,
  import map scopes and `import.meta.url` use the final response URL. Repeated imports
  of the original request URL still share one module. Inline import maps match names, URL keys and
  directory prefixes. Lookup starts at the most specific matching referrer scope
  and falls back to `imports`. Maps share a limit of 128 scopes and 512 entries per
  page. A failed dependency stays unavailable for that document. The native worker
  allows up to 500 ms of additional time across all module source loads in a realm.
  Compilation and script execution use the existing evaluation deadline. QuickJS skips
  classic scripts marked `nomodule`.
* Scripts created with `document.createElement("script")` run when attached to the
  document. Inline classic scripts run synchronously. External scripts use the existing
  resource policy and dispatch `load` or `error`. Scripts in `innerHTML` stay inert.
* The host implements a subset of DOM queries, mutations, events, promises,
  virtual timers and GET requests. It supports template cloning, custom element
  upgrades, structural node equality, document order via
  [`compareDocumentPosition`](https://dom.spec.whatwg.org/#dom-node-comparedocumentposition),
  mutation observers, capture and bubbling through composed events. Scripts
  can replace a child with a fragment, add options to a select and initialize
  legacy events with `createEvent`. The live `attributes` map supports indexed
  and named access, iteration and replacement. Attribute nodes retain their last
  value after removal. Namespace-aware attribute node methods are unavailable.
  [Nested timers](https://html.spec.whatwg.org/multipage/timers-and-user-prompts.html#timer-initialisation-steps)
  use a four-millisecond minimum delay after six levels on the virtual clock.
  Independent timers keep their requested delay within the existing work limits.
  Automatic playback batches animation callbacks into virtual frames and delivers
  initial resize and intersection measurements in a separate batch. Each queue
  allows 256 callbacks per timer drain. A callback can cancel a later one in the
  same batch. Registering another callback schedules it for the next batch.
* `Intl.DateTimeFormat` formats complete Gregorian dates in UTC for `en`, `en-US`,
  `en-GB`, `de` and `de-DE`. Use numeric year and day, a numeric, short or long
  month, or a short, medium or long date style. Numeric fields also accept
  `2-digit`. Time fields, other time zones and partial dates are unsupported.
  `toLocaleDateString` delegates unsupported formats to the embedded engine.
* `composedPath()` hides closed shadow trees from
  outside listeners. Storage areas are isolated per page.
  `structuredClone` supports primitives except symbols, plain objects (including
  null-prototype records) and arrays. It preserves cycles, shared references and
  sparse slots. Each call accepts up to 32 nested containers and 10,000 enumerable
  string keys in total, counting each array at least as much as its length.
  Unsupported values such as proxies, DOM nodes, maps and buffers, nonempty
  transfer lists and over-budget copies raise `DataCloneError`.
  A page-local `MessageChannel` delivers cloned messages through the virtual
  task queue. Each inactive port can buffer up to 512 messages.
* `fetch` and `XMLHttpRequest` support text, JSON, blobs and array buffers.
  Scripts can create in-memory `File` objects and register up to 256 live blob
  URLs per page. A GET for a blob URL reads only from the current page. Revoking
  the URL prevents future reads. File inputs have an empty `FileList`.
  Successful GETs expose the final HTTP status and URL through `Response.status`,
  `Response.url`, `XMLHttpRequest.status` and `XMLHttpRequest.responseURL`.
  `Response.redirected` records whether the transport followed a redirect.
  Clones keep these values without another request. A custom text-only
  `DocumentServices` implementation can only report 200 and the requested URL.
  The default policy hides non-2xx responses. Browser mode exposes HTTP error
  responses to Fetch and XHR when the origin checks pass.
  The HTTP fetcher preserves bytes for `application/wasm` and `application/octet-stream`.
  Other responses arrive as decoded text. Reading their bytes re-encodes the text as UTF-8.
  Inline scripts can push chunks through a default `ReadableStream` reader,
  `TextEncoderStream` and `TransformStream`. Each stream bounds its queue and
  pending reads to 512 entries. `TextDecoder` can carry incomplete UTF-8 across
  chunks. Network responses remain buffered. Pull sources, BYOB readers, general
  writable streams and media playback are unsupported.
  `AbortController` can remove event listeners registered with `{ signal }`.
  `AbortSignal.abort()`, `any()` and `timeout()` are available. Timeouts use the same
  bounded virtual clock as page timers. An already aborted signal or a same-turn
  `abort()` rejects `fetch` with its reason before the GET starts. Aborting also
  rejects reads of an unread response body. Page scripts cannot interrupt the
  synchronous host request once it has started. Host request limits still apply.
  `waitFor` advances virtual time by a bounded interval and checks the selector.
  In animated sessions it checks at the current time. Only `animationFrame`
  advances the clock in these sessions. Deferred and async scripts run in a
  deterministic queue. In ordinary sessions, a requested animation frame runs
  after 16 ms of virtual time. A render returns one snapshot and does
  not wait for an animation loop to stop. Page script errors can leave a
  partial DOM. Failed explicit actions fail the call.
* For SVG hydration, the namespace-aware attribute methods support plain names,
  `xmlns` declarations and the standard `xml:` and `xlink:` prefixes. They store
  qualified HTML attribute names. SVG classes and link targets expose live
  `SVGAnimatedString` values. Without animation, `animVal` follows `baseVal`.
  Custom XML namespace mappings are unsupported.
* Fill, click, press Enter and JavaScript use the existing actions DSL. Navigation
  supports same-origin links, simple GET forms and script-driven location changes.
  Browser mode can also navigate to another origin when the URL policy permits it.
  Pending actions continue on the destination page. Fragment changes and same-document
  history traversal keep the DOM and avoid a second GET. Actions search the
  document first, then open shadow roots. Page selectors stay scoped to their root.
  The returned HTML contains only the light DOM. To extract a shadow value, copy it
  into the light DOM in a `javascript` action. Navigation metadata is conditional on
  a matching document response.
* In a submit listener, `new FormData(form, event.submitter)` snapshots the current
  text values in tree order, including repeated names and the active submit button.
  Omit the second argument to exclude buttons. Use `getAll(name)` to read duplicates
  or pass the entries to `new URLSearchParams(data)`. A snapshot can hold up to
  4,096 entries. File inputs are omitted. Blob values, the `formdata` event and
  multipart request bodies are unsupported.
* For visual previews, precise geometry, full form semantics, browser security policies,
  service workers or complex web applications, use [Chromium](../playwright/README.md).
  WebGL, WebGPU and video playback are unsupported. For example, a Three.js
  page can expose text in HTML, but a scene drawn by its WebGL renderer is
  unavailable to the DOM worker. Use Chromium when the scene controls the data.

## Canvas pixels and WebAssembly

Use `canvas.getContext("2d")` for script-driven pixel operations. The context
supports `ImageData`, drawing state, affine transforms, clipping paths,
rectangle and polygon fills, solid and dashed strokes, arcs and Bézier curves.
`roundRect` accepts one to four numeric corner radii. Elliptical radii are unsupported.
Use `Path2D` with SVG path data to reuse shapes for fill, stroke and clip.
Paints include common named, hex and comma-separated RGB(A) colors and linear
gradients. `drawImage` can composite an unscaled region of another 2D canvas
or the same canvas using integer pixel coordinates and translation only.
All drawing uses source-over blending. The rasterizer samples whole pixels and
approximates curves with line segments. Solid lines use bevel joins. Non-uniform scaling approximates pen width.

`measureText` and `fillText` share a small fixed-width bitmap font with pixel sizes,
alignment and baselines. Latin letters use capital glyphs. Digits and a few
punctuation marks are available. Other characters render as question marks.
The embedded number formatter covers decimal and scientific axis labels in
English (US or UK) and German (Germany). The same locales support USD,
EUR and GBP with standard currency symbols. Other currencies, accounting
formats and compact notation are unsupported.
For browser fonts, antialiasing, image loading or bitmap export, use Chromium.

Each pixel buffer is limited to 4,194,304 pixels. An untouched canvas has no
backing allocation. Changing its dimensions clears the bitmap and drawing state.
SVG input is limited to 65,536 UTF-16 code units. A clip mask holds up to 65,536
spans. Linear gradients support up to 256 stops. A path can contain up to
8,192 points including curve subdivisions. A stroke can
produce up to 16,384 segments. A single rasterization allows up to 65,536 edges
and 4,194,304 scan line crossings. A text draw accepts up to 4,096 UTF-16 code units.

To extract a computed value, copy it into the document before reading the snapshot.
For example, after a page has painted its first pixel, use this request action.

```kotlin
actions {
    javascript(
        """
        const chart = document.querySelector("canvas")
        const pixel = chart.getContext("2d").getImageData(0, 0, 1, 1)
        chart.setAttribute("data-rgba", pixel.data.join(","))
        """.trimIndent(),
    )
}
```

Scripts can instantiate embedded WebAssembly bytes, including modules decoded
with `atob`. QuickJS loads [polywasm 0.2.0](https://github.com/evanw/polywasm)
on first access. It translates a subset of WebAssembly to JavaScript inside the
worker. Its validation is incomplete. For native WebAssembly or complex modules,
use Chromium.

A page can also use `WebAssembly.instantiateStreaming(fetch("/module.wasm"))`
or `WebAssembly.compileStreaming` with an `application/wasm` response. Both wait
for the whole response before compiling. The ordinary origin and size limits apply.
For other binary responses, read `response.arrayBuffer()` explicitly. The encoder
supports `encodeInto` for writing UTF-8 directly to a view of module memory.

## Styles and geometry

When a page reads styles or dimensions, the worker evaluates inline declarations,
embedded `<style>` blocks and stylesheet links inserted with `document.createElement`.
These links use the same resource policy as scripts. Links already present in the
source HTML, CSS imports and fonts cause no extra requests.

* `getComputedStyle` returns a live view. Supported rules include type, ID, class and
  simple attribute selectors, combinators, specificity, source order and `!important`.
  Common text properties and CSS variables inherit. A single `var()` can have a literal
  fallback. Values such as color names may retain their original spelling.
* `matchMedia()` and the `media` attribute on styles and links use the same fixed
  viewport. They support screen queries, comma-separated alternatives and
  `and` with minimum or maximum width and height in px, em or rem. Queries
  longer than 4,096 characters and nested `@media` blocks are unsupported.
* Inline style edits preserve quoted text and function arguments. An edit that
  would require more than 2,048 properties leaves the attribute unchanged.
* The viewport is 1280 × 720 CSS pixels. The worker estimates vertical flow, explicit
  sizes, margins, padding, borders and offsets. It handles pixels, percentages,
  viewport units, `em` and `rem`. Headings, paragraphs and the body get default margins
  unless overridden. The worker combines adjoining vertical margins of sibling blocks
  and first children in simple horizontal writing mode. It keeps flex item margins
  separate. In normal block flow, an auto-height wrapper grows with its in-flow
  child boxes, moving later siblings down. The worker checks up to 1,024 child
  nodes and 32 nested blocks per subtree and can underestimate larger trees.
  Text starts at 16 pixels (13 for the generic monospace default). Unitless
  line heights scale with each descendant's font size. An ancestor with
  `display: none` removes descendant boxes. Resize and intersection observers
  report initial measurements only.
* `scrollIntoView()` moves the viewport using estimated boxes in horizontal
  writing mode. It supports the boolean overload and start, end, center and
  nearest alignment on both axes. Smooth scrolling completes immediately.
  Nested scrolling containers and scroll margins are unsupported.
* Flex rows use explicit widths, margins and
  column gaps. With `flex-wrap: wrap` a new row starts after the tallest item
  and the row gap. Vertical flex columns support row gaps. Give the container
  an explicit height. Single lines with at most 1,024 child nodes can also
  distribute positive free space using `flex-grow`, `flex-basis` or simple
  numeric `flex` values. They support `justify-content` spacing, centering,
  end alignment and explicit cross-axis alignment with `align-items` and
  `align-self`. Intrinsic flex sizing and shrinking are unsupported.
* Grid places visible, in-flow elements in document order. Use up to 64 columns
  with fixed lengths, percentages, fractional tracks or a single repeated track
  such as `repeat(3, 1fr)`. Responsive grids can use
  `repeat(auto-fit, minmax(160px, 1fr))` or `auto-fill` with a positive pixel or
  percentage minimum. Set `grid-auto-rows` to a fixed length to stretch items
  and reserve space for following blocks. With auto rows the next row follows
  the tallest item. Give that container an explicit height. Unsupported templates
  fall back to block flow. Named lines, spanning and intrinsic track sizing are unsupported.
* The engine skips unsupported selectors and at-rules. It considers up to 524,288 UTF-16
  code units of stylesheet text and 2,048 rules per document. It does not measure glyphs,
  wrap text, shrink flex items, or paint a full page. Automatic heights and
  positions are approximations. Extraction still uses the light DOM, including
  hidden nodes, unless your script filters them.

## Inspect a render

```kotlin
import it.skrape.browser.BrowserRequest
import it.skrape.browser.dom.domBrowser

suspend fun responseStatuses(url: String): List<Int> {
    val trace = domBrowser().renderWithTrace(BrowserRequest(url))
    return trace.responses.map { it.status }
}
```

The trace contains the final `snapshot`, reported `scriptErrors` and responses
in transport order, including redirect hops. For binary responses, `binaryBody` returns
a copy of the original bytes and `body` gives a UTF-8 view. For text responses,
`binaryBody` is null. Use `isDocument` to distinguish navigations
from script and data requests. Recording makes no extra requests. Normal renders retain
no response history. Keep traces private. URLs, bodies, errors and snapshot navigation
headers can contain sensitive data.

## Record a public fixture

Use `DomBackend.record` to inspect the GET responses from **one** render. It uses
the same one-hop transport, URL checks, cookies, actions and deadline as `render`.
Approval controls retention only. A page can still send requests, including writes
if you enabled them. Restrict destinations and use public test data. Rendering,
cancellation and approval errors propagate without returning a partial manifest.

The default records only the order, document flag, method, status and reason for
each omission. To retain content, check the candidate against independently
reviewed values. This example expects the public test body `abc`. Even a matching
body can arrive with an unexpected redirect or a sensitive response header.

```kotlin
import it.skrape.browser.BrowserRequest
import it.skrape.browser.dom.DomBackend
import it.skrape.browser.dom.DomRecording

suspend fun recordExample(backend: DomBackend): DomRecording {
    val page = "https://example.test/fixture"
    return backend.record(BrowserRequest(page), source = "public", maxBytes = 3) { hop ->
        hop.url == page && hop.status == 200 && hop.contentType == "text/html" &&
            hop.headers.isEmpty() &&
            hop.sha256 == "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    }
}
```

### Read the manifest

- Version 1 uses the [CLI evidence](https://github.com/skrapeit/skrape.it/issues/413)
  conventions for a public `source` ID (`[A-Za-z][A-Za-z0-9._-]{0,63}`), UTC
  `capturedAt` and lowercase SHA-256. It also names the resource `policy`.
  This in-memory format is independent of the CLI archive. Opening a saved
  snapshot in the CLI still runs no JavaScript.
- Read `entries` in order. Each request occupies its own slot, including repeated
  URLs and redirect responses. Approved entries expose the network URL without
  the fragment, MIME information and selected response headers under lowercase
  names. Repeated values keep their order. The selection covers Location,
  Content-Type, Content-Language, Cache-Control, X-Content-Type-Options, CSP,
  Cross-Origin-Resource-Policy and CORS origin, credentials and exposed headers.
- `body` returns a fresh copy. `sha256` covers those bytes, including an empty body.
  `exactBytes` distinguishes bytes supplied by the transport from text re-encoded
  as UTF-8. A digest checks content equality. It says nothing about who sent it.
- Check `complete` before using a fixture. A non-null `omission` means the entry
  has no URL, headers, MIME type, digest or body. A denied resource may have
  no method or status. No rendered HTML snapshot or script errors are included.

### Redaction and retention

Only bodyless GETs qualify. The recorder excludes requests with credentials,
cookies, a proxy, a custom user agent or added headers, URLs or redirect targets containing a query,
`;` or `@`, responses setting cookies, denied or opaque resources, partial responses,
non-identity content encodings and text with an unsupported charset. Preflights
and writes appear as omissions. In browser modes, resources with an integrity
attribute are omitted because the worker checks integrity later. A fetch with
response headers outside the selection is marked incomplete in these modes.
This prevents a script from silently losing a header it could read.

The recorder cannot detect every secret in a
path, page, header or custom transport. Inspect the whole candidate before
approving it. Drop the entire entry by returning `false`. Never log candidates.

The session limits still apply (144 requests, 4 MiB per response, 16 MiB total).
`maxBytes` caps retained bodies at 0–16 MiB and defaults to 16 MiB. The recorder
allows 144 slots including denied attempts, 64 selected header values per hop and
16 Ki characters for their names, values and MIME type. A recording limit sets
`truncated` and omits the affected content without keeping a prefix. Once slots
run out the manifest stops growing. Recording limits do not stop the page.

The library writes no files. Release the recording, callback references and body
copies when done. Garbage collection does not guarantee immediate erasure.
If you export a fixture, review all retained data, restrict access, set an expiry
and delete all copies, including logs and backups, under your retention policy.

## Replay a trusted fixture

Use the in-memory result of [record](#record-a-public-fixture) to rerun an approved
page after the source server has stopped. **This executes JavaScript.** Treat
every retained page and module as code. Use a disposable test environment with
outbound traffic disabled, a trusted renderer and pure URL predicates.

```kotlin
import it.skrape.browser.BrowserRequest
import it.skrape.browser.dom.DomRecording
import it.skrape.browser.dom.domBrowser
import it.skrape.browser.htmlDocument

suspend fun checkOffer(recording: DomRecording, origin: String) {
    val paths = listOf("/start", "/offer", "/offer.js", "/price")
    val allowed = paths.map { origin + it }
    val backend = domBrowser(allowUrl = { it in allowed })
    val request = BrowserRequest(origin + "/start").apply { actions { waitFor("#ready") } }
    val page = backend.replay(request, recording)
    val offer = page.htmlDocument { findSingle("main[data-offer]") }
    check(offer.attribute("data-offer") == "NX1-256-BK")
    check(offer.findSingle(".now").attribute("data-eur-cents") == "49900")
}
```

### What must match

- Replay supports version 1 recordings in memory, created with the same library
  and `SAME_ORIGIN` or `BROWSER` policy. There is no import from a file, DOM
  trace, CLI archive or browser profile. Use the same worker build and resource
  profile. A missing or incompatible bundled executable fails the render.
- Both calls need a public start URL without a fragment. CSS waits are optional.
  Headers, proxies, other actions, write-enabled mode and cookie assignments
  are unsupported. Replay uses the recorded `followRedirects` setting and
  never calls the live navigation template or fetcher. URL restrictions still
  apply at every hop, including external grants and redirects. A custom renderer or URL callback
  runs in the caller's process and must enforce its own isolation.
- The host checks omissions, truncation, bounds, order, body hashes and
  ambiguous Location or Content-Type headers before starting scripts. Only
  recorded response headers are available. The HTTP reason phrase is empty.
  Keep the original approved object. A body hash cannot authenticate a fixture.
- One ordered cursor matches GETs by network URL, document or resource kind,
  request mode and credential mode. Two reads of the same URL consume two
  responses. An unexpected, denied or unconsumed request fails with
  `BrowserFailure`. A mismatch reports a one-based hop without the URL or body.
  Fix or review the recording before retrying. There is no live fallback.

The bundled renderer launches a fresh worker per document and discards it on
completion, timeout or cancellation. The session starts with an empty cookie
jar. Page storage and pending timers do not survive worker exit. The ordinary
bounded virtual timers and request deadline apply. Replay does not reproduce
network latency, wall time, randomness, service workers or an existing login.
Release the recording and body copies when done. The bundled JVM executable
uses the usual private temporary directory, removed at normal JVM exit.

### CI regression with the CLI offer rule

The [worker test](src/jvmTest/kotlin/it/skrape/browser/dom/DomReplayWorkerTest.kt)
uses the [offer recipe](../../cli/contracts/v1/examples/offer.json) from
[#429](https://github.com/skrapeit/skrape.it/issues/429). Warm the dependencies,
bundled worker and test assets once. On a runner with only loopback networking,
run the following from the repository root. Gradle's offline flag controls
dependency resolution. Enforce network isolation separately.

```sh
./gradlew --offline -PdomTests=true :browser:dom:jvmTest --tests '*DomReplay*'
```

The test captures a redirect, an HTML page, a module and two reads of
`/price`. It shuts down the shop before both replays. Each uses exactly five
requests. A timer updates the selected offer from 48,900 to 49,900 cents.
Denying the module must stop at hop 3. Treat this as a failed acquisition.
Never infer a deleted product or rewrite the baseline from that failure.

To test a rule change separately, use the [CLI regression guide](../../cli/README.md#validate-and-regression-test-local-fixtures)
with its saved public HTML. Run `skrape test job.json --against baseline --key id`
against the fixed input. Use `skrape diff baseline candidate --key id`
for two saved runs with the same rule. CLI replay reads the saved input without
executing any of its scripts. If both input and rule changed, run both controls
before drawing a conclusion.

## Network and isolation

Use trusted starting URLs. The parent performs HTTP requests, checks `allowUrl` on
each hop without the URL fragment, and keeps session cookies host-scoped.
The default allows HTTP(S) page destinations, including redirects. Script resources
are same-origin unless explicitly allowed. `allowExternalResource` grants **read access** to those URLs, including to
page scripts. Only grant it to trusted content. Initial request credentials and
headers, including a custom user agent, are scoped to the initial origin. Request
headers override configured defaults regardless of capitalization. An application accepting arbitrary URLs needs its own egress
controls, including IP and DNS checks and transport-level response limits.

```kotlin
val site = domBrowser(
    allowUrl = { it.startsWith("https://example.org/") || it == "https://cdn.example.org/app.js" },
    allowExternalResource = { it == "https://cdn.example.org/app.js" },
)
```

### Browser resource policy

Choose the permissions that page scripts need. All modes apply `allowUrl` to the
document, subresources and every redirect. The two browser modes use the same
CORS and CSP checks.

| ResourcePolicy | Requests initiated by page scripts | When to use it |
| --- | --- | --- |
| `SAME_ORIGIN` (default) | Same-origin GETs plus explicit external read grants. No document CSP checks. | Existing feeds with a small, known set of resources. |
| `BROWSER` | GETs with browser checks for cross-origin reads. No custom request headers or cross-origin cookies. | Pages backed by CDNs and public JSON APIs. Cloud Studio uses this policy. |
| `BROWSER_WITH_REQUESTS` | Also permits custom headers, preflights, writes and credentialed reads. | Trusted pages with an explicit destination allowlist. |

If your scraper already knows the API request, it can send it directly with
`HttpFetcher`. For example, your code can post a GraphQL query for the next page
while rendered third-party scripts retain GET-only access.

```kotlin
import it.skrape.browser.dom.ResourcePolicy
import it.skrape.browser.dom.domBrowser

val browser = domBrowser(
    resourcePolicy = ResourcePolicy.BROWSER,
    allowUrl = { url ->
        url.startsWith("https://shop.example.org/") ||
            url.startsWith("https://cdn.example.org/") ||
            url.startsWith("https://api.example.org/")
    },
)
```

With a custom transport use `backend.withResourcePolicy(ResourcePolicy.BROWSER)`.
Forward the generated Origin header and preserve response policy headers and
individual redirect hops. In browser mode `allowExternalResource` has no effect.
Custom renderers are responsible for enforcing document execution policies.

* The bundled renderer distinguishes classic scripts and stylesheets from modules,
  CORS-enabled elements, Fetch and XHR. It checks cross-origin grants on every hop.
  An opaque Fetch response has status zero, an empty URL and no readable bytes.
* In both `BROWSER` and `BROWSER_WITH_REQUESTS`, a same-origin classic script can load as
  `text/plain` without `X-Content-Type-Options: nosniff`. Modules always require
  a JavaScript MIME type. A cross-origin hop or `nosniff` also requires a
  JavaScript MIME type for classic scripts and `text/css` for stylesheets.
* The bundled worker checks enforcing CSP headers and head meta policies in parse
  order. Headers and meta policies share a 64 KiB UTF-8 budget per document.
  It supports default, script, style and connection source lists, element
  and style attribute overrides, nonces, inline hashes, subresource integrity,
  base URI and simple form destinations. Multiple policies must all allow the load.
  Integrity checks on decoded text use UTF-8. A restrictive script policy also
  disables the page's ordinary string evaluation and function constructors.
  WebAssembly compilation requires an applicable evaluation grant. Under
  `strict-dynamic`, dynamically loaded scripts and module imports can load
  without an additional host grant. Parser-inserted scripts still need a nonce or hash.
* Use Chromium for full web platform semantics. The worker does not implement
  the full SameSite model, CSP reporting, Trusted Types or opaque sandbox origins.
  It upgrades HTTP subresources under `upgrade-insecure-requests` before applying
  the source list and the caller's destination filter.
  It conservatively rejects cross-origin resources with same-site CORP.
  CSP support covers the supported page APIs and is not an isolation boundary.
  Keep the process sandbox, URL restrictions and network controls enabled.

### Script requests for trusted pages

`ResourcePolicy.BROWSER` permits GET requests without page-supplied headers or
bodies. Even an explicit `Accept` header requires the extended mode. For a trusted
page that needs custom request headers, cookies on cross-origin reads or writes,
choose `ResourcePolicy.BROWSER_WITH_REQUESTS` and restrict the destinations.

```kotlin
val browser = domBrowser(
    resourcePolicy = ResourcePolicy.BROWSER_WITH_REQUESTS,
    allowUrl = { url ->
        url.startsWith("https://shop.example.org/") ||
            url.startsWith("https://api.example.org/")
    },
)
```

This enables Fetch and XHR with GET, HEAD, POST, PUT, PATCH, DELETE and OPTIONS,
up to 64 ASCII header fields (16 KiB total) and a UTF-8 text body of at most
64 KiB. Only use it when the page may send requests that change server state.
Simple requests can reach a server even if CORS prevents reading its response.
Cloud Studio continues to use the GET-only policy.

The parent filters reserved headers, issues credential-free OPTIONS requests for
non-simple cross-origin requests and checks allowed methods and headers before
sending the actual request. Preflight results are cached for at most two hours
within the same session. Authorization needs an explicit header grant. A change
of origin strips Authorization and blocks redirects that would forward a body.
The worker only receives exposed response headers. Set-Cookie is never exposed.

Fetch with `credentials: "include"`, XHR with `withCredentials` and elements
with `crossorigin="use-credentials"` can use host-scoped session cookies.
Imported modules inherit the credentials mode of the loading module. A later
import of a cached dependency keeps its original mode. For different hosts or
schemes, only Secure cookies marked SameSite=None qualify.
The original navigation credentials stay at the original origin. No persistent
browser profile, client certificates or authentication prompt is available.

A fresh process handles each document. The parent limits concurrent processes
(default eight per renderer), enforces a session deadline and kills the worker on
cancellation. On Linux the worker installs a syscall filter before reading the
document. macOS applies a sandbox profile at launch. Workers cannot open network
connections. The session allows 64 actions, eight documents, ten hops per navigation
and 144 requests. The parent checks sizes after transport buffering
(4 MiB each and 16 MiB total, counting raw binary or UTF-8 text bytes). The serialized reply including diagnostics
must fit in 4 MiB. These limits do not bound the JVM heap or total process RSS.

## Adapters and testing

`DomBackend` in `commonMain` accepts a `ScriptRenderer` and a suspending
`(Request) -> SkrapeResponse`. The transport must disable automatic redirects,
honour the proxy and deadline, and return a single response. The renderer gets
document-scoped `DocumentServices` for resources and cookies. A denied initial
resource or non-2xx response yields `null`. A denied redirect, transport failure or
exhausted session budget aborts the render. A `ScriptNavigation`
reports how many actions completed before a new GET. See [the portable tests](src/commonTest/kotlin/it/skrape/browser/dom/DomBackendTest.kt)
for examples without a network or JavaScript runtime.

### Module boundaries

Consumers need just `it.skrape:skrapeit-browser-dom`. Each document runs in a
separate process. The Kotlin/Native worker is built independently and its
private modules have no Maven coordinates.

| Component | Responsibility |
| --- | --- |
| [Session](src/commonMain/kotlin/it/skrape/browser/dom) | The browser DSL, actions, cookies, redirect policy, limits and optional trace |
| [JVM adapter](src/jvmMain/kotlin/it/skrape/browser/dom) | HTTP transport, process isolation, cancellation and pipe I/O |
| [Protocol](protocol/it/skrape/browser/protocol/WorkerWire.kt) | Frame tags and limits compiled into both sides |
| [Page host](worker/src/commonMain/kotlin) | Parsing, script order, URL resolution, styles, DOM handles and serialization |
| [Runtime](worker/runtime) | A QuickJS realm per active page, native callbacks and process I/O |
| [Web APIs](worker/web) | Page-facing TypeScript modules for events, controls, layout, networking, canvas and WebAssembly |

[DomBridge](worker/src/commonMain/kotlin/DomBridge.kt) walks the parser tree in
Kotlin. `isEqualNode` compares two subtrees in one host call. `TreeWalker` only
needs handles for matching nodes. When a mutation observer watches
`insertAdjacentHTML`, the parser returns the inserted nodes in document order.

The [DOM adapter](worker/web/dom.ts) preserves JavaScript object identity and
crosses shadow boundaries for composed root queries. Kotlin copies subtrees
iteratively within the page budget. When [custom elements](worker/web/custom-elements.ts)
are registered, the adapter inserts cloned children individually so their
constructors can run in order. The [resource loader](worker/web/resources.ts)
tracks dynamically inserted scripts and stylesheets, including nested `document.currentScript` changes.

The page host runs on the JVM with a fake realm for portable tests. The native
suite runs the six scripted WPT tree-construction cases on QuickJS-NG. The JVM
browser contracts also run against HtmlUnit.

```sh
# Portable tests without native resources
./gradlew :browser:dom:jvmTest :browser:dom:jsNodeTest

# Release builders on Apple Silicon with Xcode, JDK 25, the Android SDK, Node.js and npm
./gradlew -p browser/dom/worker bundleWorkers
./gradlew :browser:dom:jvmTest -PdomTests=true -PplaywrightTests=true
```

The second flag also runs the Chromium comparison. Two loopback origins exercise
real HTTP responses without request interception or synthetic CORS headers.

The [TodoMVC tests](src/jvmTest/kotlin/it/skrape/browser/dom/TodoMvcTest.kt) run with
`-PdomTests=true`. The opt-in JVM tests read the 13 application paths and assets through
[browser-fixtures](https://github.com/skrape-it/browser-fixtures). Gradle downloads the [pinned upstream archive](https://github.com/tastejs/todomvc/tree/ff43b02e59dfa604386bb382034b2cd07c2bcd8a/examples)
once per build directory and verifies its SHA-256 digest. Use `:browser:dom:prepareTodoMvc`
to populate the archive cache. Run the JVM tests once online to resolve the fixture JAR. The test serves the original distributions
directly from the ZIP. No fixture is packaged with the library.

Each app must show the entered text exactly once, check and uncheck the item, and
update its remaining count from one to zero and back to one without script errors.

| Runtime | TodoMVC distributions |
| --- | --- |
| QuickJS-NG with classic scripts | Backbone, Ember, JavaScript ES5, JavaScript ES6, jQuery, Preact, React, React Redux |
| QuickJS-NG with module imports | Angular, Lit, Svelte, Vue, Web Components |

The same opt-in suite checks unmodified Chart.js 4.5.1 with animation and responsive
resizing disabled. It verifies bar updates, axis labels, a title, a legend and
pixel samples from bars, straight lines and curved lines. The WebAssembly tests
also check 32-bit and 64-bit hashes from xxhash-wasm 1.1.0.
Run `:browser:dom:prepareChartJs` and `:browser:dom:prepareXxHash` to cache the
SHA-256-verified scripts for offline testing. The tests serve them locally.
A loopback HTTP test checks a binary WebAssembly module and opaque bytes over XHR.

The [shared web build](worker/tools/build.gradle.kts) installs the locked npm tools
once for both renderers. It checks the page adapters in strict TypeScript mode
against ES2022 without browser globals from `lib.dom`. At build time esbuild
bundles the modules into one script and the pinned QuickJS-NG compiler turns that
script into bytecode. The portable build embeds a minified version of the same
entry point with its Kotlin/JS host. Page scripts always enter the engine as source.
Consumers need neither Node.js nor npm.

The worker build resolves three native SDK classifiers of
`it.skrape:quickjs-ng-kt:0.18.0-3` from Maven Central for development and releases.
For a local [rehearsal](../../CONTRIBUTE.md#rehearse-a-release),
`ORG_GRADLE_PROJECT_quickJsRepository` redirects just this module to a staged
repository. The version and hashes remain fixed. This build dependency never
enters the consumer's POM or Gradle module metadata.

Each SDK archive is checked against its SHA-256 pin before extraction. Kotlin/Native
compiles the worker bridge during C interop and links the SDK's static library.
Build every architecture with the same SDK so the bytecode matches the runtime.

See the [QuickJS license](worker/QUICKJS-LICENSE), [polywasm license](worker/POLYWASM-LICENSE),
[WPT license](worker/WPT-LICENSE.md) and [parser notices](../../html-parser/src/commonMain/resources/META-INF/skrapeit-html-parser/THIRD-PARTY-NOTICES.txt).
The JVM artifact combines the SDK's engine and Unicode notices with the Kotlin/Native
runtime licenses in `it/skrape/dom/NATIVE-NOTICES.txt`. When upgrading, check the license
files, toolchain and sysroots, update the version and hashes in `worker/build.gradle.kts`,
and rebuild all workers and embedded bytecode.
