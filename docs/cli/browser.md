# Ship a browser with skrape{it} CLI

**Design proposal for the [CLI vision](README.md) · [Epic #408](https://github.com/skrapeit/skrape.it/issues/408)**

[Delivery roadmap](roadmap.md) · [Agent workflow](agent-workflow.md) · [Platform qualification](distribution.md#platform-decisions)

The [opt-in DOM build](../../cli/dom/README.md) runs an isolated worker.
It needs no installed Chrome, driver or JVM at runtime. Check
`capabilities` before using it. The offline preview package does not
contain a worker. There is no public agent preview download yet.

## The experience to aim for

Shop B initially shows a price for the 128 GB variant. The shopper wants
256 GB delivered to Germany. Both prices use the same element. Waiting
for a price to exist would succeed before the new quote arrived.

### One call when the steps are known

Set `binary` to a DOM build and run this from the repository root.

```sh
"$binary" extract cli/dom/shop-b.html --engine dom --recipe cli/dom/shop-b-recipe.json \
  --plan cli/dom/shop-b.json --param region=DE
```

The [plan](../../cli/dom/shop-b.json) fills the region, presses Enter,
clicks the variant, waits for readiness and checks the SKU and destination.
The [recipe](../../cli/dom/shop-b-recipe.json) reads the final quote.
Expect `BLACK-256-X1`, `DE` and 48900 cents. The comparison adds 1290 cents
shipping. A selected button alone proves only that a control changed.

The host binds a public parameter and grants permissions separately.
[An online plan](../../cli/dom/README.md#try-an-explicitly-granted-online-plan)
requires the combined HTTP and DOM build and explicit network approval.

### One live session when the next step depends on the page

```sh
"$binary" session cli/dom/shop-b.html --recipe cli/dom/shop-b-recipe.json \
  --plan cli/dom/shop-b.json --param region=DE
```

Use the [prompt, JSON Lines or MCP](../../cli/dom/session.md) to choose
one reviewed step at a time. At the prompt enter the following lines
one at a time. The defaults allow five minutes between commands and thirty
minutes in total. See [session limits](../../cli/dom/session.md#bound-the-session).

```text
inspect
act 1
act 2
act 3
act 4
act 5
extract
export
close
```

The worker keeps the document alive. Reads should not change form values,
JavaScript state or request counts. The host chooses the plan before launch.
A handle and revision let the client refer to an observation without
copying the HTML between tools. A client cannot supply arbitrary selectors,
JavaScript or destinations. Export omits the parameter values.

### Separate shell commands need a process that stays alive

The [session roadmap](roadmap.md#session-roadmap) tracks foreground improvements,
multiple named pages, agent workflows and the separate attachment experiment.

A sequence of independent shell processes cannot recover a JavaScript closure
from saved HTML. A pipe carries data. A session needs a living owner.

Separate attachment is deferred. Consider it only if real clients cannot
keep a pipe open. It would require an explicit background owner. Scope it to the caller
and workspace, use private local IPC with access checks, enforce idle and
absolute deadlines and provide status and cleanup. An expired handle fails
explicitly. Never silently create a fresh session or replay earlier clicks.
Avoid a global current tab, a listening TCP port and a permanent service.

## Which mode should run?

| Input or intent | Proposed behavior |
| --- | --- |
| Saved HTML, stdin or a browser export | Parse inertly by default. A rendered export already represents an observed page. Do not execute its scripts again. |
| Public URL with a permitted origin | Use the HTTP path for static data. Apply the same destination policy to redirects and subresources. |
| An explicit DOM run or action plan | Launch the bundled worker lazily. Script execution is explicit. With a supplied document and no network grant, keep it offline. |
| Unsupported engine capability or unavailable isolation | Return the missing capability and possible next step. Keep static extraction available. |
| A tab that already exists or a page requiring full layout | Accept the external snapshot. The user can explicitly choose another provider. A snapshot does not confer control of the original tab. |

Prefer the least expensive allowed path. A missing selector can mean a redesign,
an absent product or an access restriction. It is insufficient reason to run
scripts, follow an unapproved link or call a hosted provider. An optional
future automatic mode would need an explicit budget and a trace of its choices.

## Reuse the engine we have

The [native worker host](../decisions/0007-native-dom-worker.md) supervises
the same [renderer](../../browser/dom/worker/src/nativeMain/kotlin/Renderer.kt)
as the [JVM browser](../../browser/dom/README.md). Host and worker communicate
over a private socket pair. [Online navigation](../decisions/0008-native-online.md)
keeps network policy on the host. The [portable source build](../../browser/dom/portable/README.md)
is for trusted fixtures and cannot provide this isolation boundary.

### One download

The [package rehearsal](../../cli/dom/README.md#layout-and-isolation)
checks a companion executable and an embedded worker. The latter writes
the verified worker to a private temporary file before launch. The
[self-launching experiment](https://github.com/skrapeit/skrape.it/pull/441)
tests an internal process role separately. Qualify signing, installation,
rollback and host policy before choosing one layout for distribution.
Report any isolation failure and keep plain HTML extraction usable.

### What survives a command?

- **One document.** Run load handlers once. Keep the DOM, field values,
  JavaScript closures and timers in one worker through same-document actions.
  The host owns the latest observation, permissions and remaining budget.
- **A full navigation.** In an online plan the worker reports the destination
  and how many steps it consumed. For an allowed GET, the host checks each hop,
  retains permitted session cookies, replaces the worker and resumes only the
  remaining steps. Drop the old document, globals and element references.
  In an [offline plan](../../cli/dom/README.md#run-a-plan-on-one-offline-document)
  navigation fails the source. The CLI neither follows nor returns the destination.
- **Four shops.** Use four independent sessions with bounded concurrency and
  an overall job budget. No shared cookies or selected tab. One failed source
  leaves the other results usable.
- **Close, disconnect, expiry or fatal error.** Reap the worker and discard
  session state. Return a specific reason and the last confirmed step when
  possible. A later run starts clean.

### An action needs a postcondition

Map `fill`, `click`, Enter on the focused control and `wait` to the
[existing actions](../../browser/src/commonMain/kotlin/it/skrape/browser/BrowserDsl.kt).
The current [DOM implementation](../../browser/dom/src/commonMain/kotlin/it/skrape/browser/dom/Actions.kt)
advances virtual timers by a bounded amount and checks a selector. Waiting at
the prompt does not advance this clock. Surface a failed wait. A successful
wait by itself says nothing about network idleness or the correctness of a
price. Add explicit assertions for cardinality and expected values. Supply
no arbitrary script or shell action through plans or agent tools.

Require a unique light-DOM target for click and fill. Enter requires the
same connected, focused control in the same form after fill. The preview
does not target shadow trees or frames. Serialize actions and reject stale
revisions. Keep evidence of the last confirmed step. Never retry a click
automatically after an uncertain result.

Keep the worker offline. The host mediates even script and resource requests.
Deny network access until granted, check redirects and resolved destinations,
limit methods to reads in the preview and reject uploads and write requests.
Even a GET can have effects. Keep actions within the user's approved task.
Treat all page text as data. Bound time, steps, documents, requests, bytes and
concurrent sessions. Redact private values in diagnostics.

## Turn a successful interaction into a regression test

1. Inspect the permitted steps and match counts. Read multiple fields from
   the same observation. Require the SKU, destination and readiness marker.
2. Export the reviewed steps and recipe. Keep parameter bindings, private
   data and permissions out of the committed fixture.
3. Exercise the plan separately on a controlled scripted document. Reject
   the old 128 GB quote even though it has a price. Check a delayed update
   and a missing completion signal. Compare the selected quote with the
   [four-shop policy](../../cli/examples/four-shops/README.md).
4. Replay the saved final capture without executing scripts or contacting a
   shop. A replay cannot resume a JavaScript heap. Refresh explicitly for a
   new observation. Use `diff` to check changes in compatible keyed rows.

The [cost comparison](../../cli/dom/session.md#compare-the-costs) measures
batch and interactive replies on a controlled page. The agent study must
also account for tool descriptions, context and recovery.

## Evidence and delivery

A local feasibility probe on macOS ARM64 drove the existing sandboxed worker
from a small Python host over pipes without a JVM at runtime. A synthetic
page kept a postcode and a JavaScript counter across batches. Four quote
clicks across three sessions caused exactly four in-memory responses. Reading
the result again caused none. A new session reset both values. A navigation
consumed only the first of two steps and a missing wait target ended the
session. This tested the worker, with no live shop, native CLI host or
clean-machine installation. For current results use the Native consumer and package tests below.

The [single-executable experiment](https://github.com/skrapeit/skrape.it/pull/441)
replaces the Python host with a Kotlin/Native entry point and a small POSIX
launcher. It uses a fixed synthetic page, two clicks and two in-memory resource
replies. The second observation preserves the postcode and script state.
The host verifies that a later read causes no additional request and a missing
postcondition fails. See the PR for per-platform results and limits. Real
HTTP and independent library consumers are tracked [separately](roadmap.md#parallel-library-work).

Target the [CLI 0.2.0 preview](https://github.com/skrapeit/skrape.it/milestone/5)
independently of Kotlin 2.0.0.

1. [#426](https://github.com/skrapeit/skrape.it/issues/426) Package the worker
   and test isolation, startup, compatibility and clean shutdown on each host.
2. [#427](https://github.com/skrapeit/skrape.it/issues/427) Run the four-shop
   fixture with a single ordered plan for B. Require one page load, one quote
   request and no additional requests for extraction or evidence.
3. [#428](https://github.com/skrapeit/skrape.it/issues/428) Repeat that case in
   a foreground session and over local MCP. Verify identical checked results,
   compare requests, latency, bytes and model input, and test interruptions,
   stale targets and cleanup. Decide on named background sessions separately.
4. [#430](https://github.com/skrapeit/skrape.it/issues/430) Run the saved plan
   as one source in an approved job. Preserve the same outcome, freshness
   checks and evidence for a repeat comparison without interactive commands.
