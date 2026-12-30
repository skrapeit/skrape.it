# Check an entire browser plan before the first action

[Issue #462](https://github.com/skrapeit/skrape.it/issues/462) ·
[Interaction roadmap](../roadmap/interactions.md) ·
[Current backend support](../2.0/browser.md)

## Decision

Keep the existing browser API and Remote protocols for ordinary requests.
Use a separate, opt-in plan and executor for operations that require new
capabilities. [Live conditions](../2.0/browser.md#wait-for-a-new-price-in-an-existing-element)
implement the first subset in the development build after rc.3. The separate
[Remote v3 endpoint](../../browser/remote/README.md) accepts that subset.
[Typed controls](../2.0/browser.md#select-a-size-and-open-a-delivery-menu)
are a separate opt-in for direct Chromium CDP. A `BrowserControlExecutor`
declares `supportedControls` independently of actions and conditions.
The JVM CDP adapter offers [one terminal PNG or PDF](../../browser/cdp/README.md#capture-an-invoice-after-one-purchase).
The 2.0 release criteria stay unchanged.

Consider a form submit followed by a wait for a new price and a screenshot.
If the selected engine cannot capture the screenshot, reject the whole plan
at step 3. Starting a second browser to take the screenshot could submit
the form twice.

## Kotlin compatibility

| Existing contract | What stays stable and why |
| --- | --- |
| [BrowserStep and BrowserStep.Element](../../browser/src/commonMain/kotlin/it/skrape/browser/BrowserBackend.kt) | Keep both sealed hierarchies closed. Adding a subtype breaks exhaustive Kotlin `when` expressions on recompilation. An already compiled expression can throw when given an unfamiliar subtype. |
| [BrowserAction and BrowserSupport](../../browser/src/commonMain/kotlin/it/skrape/browser/BrowserCapabilities.kt), `Key` | Keep all enum entries and their order. A new entry has the same exhaustive handling risk. An adapter using `entries.toSet()` could also claim support accidentally. |
| `BrowserBackend` | Keep the single abstract `render` method and default capability lookup. Existing implementations and lambdas need no new method. A null action set still means unknown. An empty set still means render only. |
| `BrowserRequest`, `BrowserCapabilities`, `Navigation`, `BrowserSnapshot` and nested capability records | Preserve parameter names for named calls, order for positional calls and destructuring, and existing defaults. Appending a defaulted property can change JVM constructor, `copy` and synthetic default method descriptors used by compiled clients. |

## Opt in per operation

Keep one ordered list. Wrap each existing action unchanged and give each
new operation a typed payload. [BrowserPlan](../../browser/src/commonMain/kotlin/it/skrape/browser/BrowserPlan.kt)
preserves the original operation indexes. Conditions return the existing
`BrowserSnapshot`. CDP capture pairs it with one bounded file requested
immediately after the last operation. An unsupported output reports that
position before executing any action. A backend declares exact versioned identifiers and limits
for the selected mode. One capability never implies another.

| Example identifier | Requirement |
| --- | --- |
| `condition.text@1` | Wait for a text condition on the live page within the request deadline. A CSS wait alone cannot satisfy it. |
| `condition.attribute@1` | Compare a present attribute on the first match. |
| `condition.count@1` | Compare the total match count, including zero. |
| `condition.predicate@1` | Repeat a trusted boolean expression under the same deadline before the final read. |
| `condition.visibility@1` | Check CSS visibility and a positive layout box, or wait for the element to disappear or fail that check. |
| `control.select@1` | Select a unique enabled option by value. |
| `control.check@1`, `control.uncheck@1` | Check or uncheck an enabled checkbox. Each direction requires its own declaration. |
| `control.scrollTo@1` | Scroll an element into view. |
| `control.hover@1` | Move the browser pointer over an element without clicking. |
| `observe.navigation@1` | Watch one click for a main-frame navigation of the requested kind to an exact URL. |
| `observe.response@1` | Watch one click for a new main-frame Fetch or XHR request matching the final URL, method and response status. |
| `result.json@1` | Evaluate a trusted expression once and return a bounded value. Executing a script alone gives no result capability. |
| `output.png@1` | Return a bounded viewport PNG alongside the snapshot. |
| `output.pdf@1` | Return a bounded document PDF alongside the snapshot. |

1. Freeze the URL, options and ordered operations. Validate the request,
   payload sizes, policy and shared deadline. Declarative CLI and MCP plans
   must reject both raw JavaScript and computed JavaScript results. Trust
   comes from the caller's configuration, never a flag in the submitted plan.
2. Select one executor for the full plan. Use `BrowserCapabilities.validate`
   for the existing actions and options. Preserve their original positions
   when mapping errors back from a filtered action list. Check the full
   combination, including limits, on that same executor.
3. Require explicit support for every new operation. Missing declarations,
   unknown revisions and unavailable options fail before loading a page,
   sending a worker a document, opening a file or invoking an action.
   A legacy backend can still handle an ordinary request.
4. Execute the validated plan once. A runtime timeout or cancellation can
   follow a successful click. Never retry a prefix, downgrade or silently
   switch engines.

## Observe a click

A [click and its observation](../2.0/browser.md#wait-for-navigation-or-a-response-after-one-click)
share one operation index. Start listening before the mouse press so a fast
event cannot arrive between two steps. Stop listening on every exit.
`BrowserObservationExecutor` extends `BrowserPlanExecutor`. Require both
`BrowserAction.CLICK` in the selected mode and the matching identifier in
`supportedObservations`. Only direct Chromium CDP opts in. Keep ordinary
clicks and the Remote wire formats unchanged.

## File transfers on direct Chromium

The [local file API](../../browser/cdp/README.md#upload-files-and-collect-one-receipt)
pairs a validated prefix with a terminal attachment click. The optional
`input.files@1` step supplies caller-owned bytes before the `output.attachment@1`
click. Both contribute to the operation limit. The CDP adapter checks the whole
combination before navigation and uses one browser session and deadline.
No file operation is part of the Remote wire format or ordinary requests.

## Remote compatibility

- [Evaluation](../2.0/browser.md#read-a-javascript-value-with-its-page) appends
  an optional predicate and one indexed read. A `BrowserEvaluator` opts into
  each separately. For a dedicated v3 result route the operator fixes the
  sources. Advertise the read and its step count. Reject client expressions,
  mismatched result indexes and invalid JSON. Ordinary endpoints never
  enable evaluation implicitly.
- Keep v1 for ordinary requests and v2 for named proxy profiles. Preserve
  integer `timeoutMillis`, action shapes and the matching response version.
  Some old decoders ignore additional fields on individual steps. Never
  express a new requirement as an extra field on a v1 or v2 action.
- A v1 or v2 request with an unknown action or key now returns HTTP 422
  and the zero-based JSON index, just like an unsupported engine action.
  Decoding stops at the first error. Other decoding errors, including
  incompatible envelope versions, still return 400.
- Reserve a separate authenticated v3 endpoint for extended plans with
  strict operation and option decoding. An older server must see no
  executable fallback. Use an authenticated capability lookup without
  rendering. Ignore unknown advertised identifiers. Reject any requested
  operation without an exact match. The server repeats all checks on
  the final plan even after a successful lookup.
- For v3 operation failures return 422 with a zero-based index and a
  fixed reason code. Validate the index against the original plan before
  showing a one-based step number and the locally known operation.
  Treat an invalid index as a protocol error. Keep URLs, selectors,
  headers, field values, scripts, unknown identifiers and raw error bodies
  out of diagnostics.

## DOM worker boundary

[WorkerWire](../../browser/dom/protocol/it/skrape/browser/protocol/WorkerWire.kt)
reserves counts through 64 for actions and higher tags for controls. The
current host sends scripts and reads a document reply. Desktop sessions
check `skrape-dom/1` before sending document bytes. The JVM uses a bundled,
digest-checked worker. Existing online navigation can precede worker startup.

The JVM condition executor uses the existing session and bounded preview
reply to read a predicate. Only the predicate repeats. There is no new wire tag.

For an extended operation that needs a new worker message, use a distinct
worker revision with an explicit readiness check **before navigation**.
Require a matching verified worker and supported limits. Reject an unknown
revision without sending document bytes. Keep the existing wire format for
legacy requests. A digest check alone does not establish feature support.

## Verification

- [Portable contract](../../browser/src/commonTest/kotlin/it/skrape/browser/BrowserPlanContractTest.kt)
  exercises the proposed gate with a legacy backend, a later unsupported
  action, an incompatible output revision and the declarative script policy.
- [Remote HTTP tests](../../browser/remote/src/jvmTest/kotlin/it/skrape/browser/remote/RemoteRendererTest.kt)
  send an independent v1 payload and count renders after rejection.
  [Worker tests](../../browser/dom/src/commonTest/kotlin/it/skrape/browser/dom/PageStateTest.kt)
  count bytes sent on a mismatched handshake.
- Run [ABI and staged consumer checks](../../CONTRIBUTE.md#reviewing-public-api-changes).
  The [consumer](../../examples/published-kmp/src/commonTest/kotlin/it/skrape/consumer/PublishedBrowserContractTest.kt)
  compiles named calls and exhaustive expressions against staged artifacts.
  For JVM binary compatibility, keep the consumer source from the baseline.
  Compile its legacy calls against the previous artifacts and run the same
  classes against the candidate without recompiling. Compile the current
  consumer separately against the candidate. It can use newer APIs.
  Follow the [upgrade and rollback checks](../2.0/migration.md#rehearse-a-browser-upgrade).
