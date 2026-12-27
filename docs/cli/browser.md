# Ship a browser with skrape{it} CLI

**Design proposal for the [CLI vision](README.md) · [Epic #408](https://github.com/skrapeit/skrape.it/issues/408)**

[Delivery roadmap](roadmap.md) · [Agent workflow](agent-workflow.md) · [Platform qualification](distribution.md#platform-decisions)

Download one platform package, open a page, act on it and extract a checked
result. A user with a supported machine should be able to do that without
installing Chrome, a driver, a JVM or an agent runtime. The proposed commands
below describe an interface to build. The [existing Kotlin browser](../../browser/dom/README.md)
already provides much of the behavior.

## The experience to aim for

Shop B initially shows a price for the 128 GB variant. The shopper wants 256 GB
delivered to Berlin. Both prices use the same CSS class. Waiting for the price
to exist would succeed before the new quote arrived.

### One call when the steps are known

```sh
skrape run --engine dom --allow-origin https://b.example \
  --url https://b.example/nova-x1 \
  --fill '#postcode' 10115 \
  --click '#size-256' \
  --wait-for 'main[data-offer="NX1-256-BK"][data-delivery="10115"][data-ready="true"]' \
  --recipe offer.json
```

Open the page once. Run the steps in command-line order in the same session.
Apply the [offer recipe](README.md#from-one-field-to-a-repeatable-job) to the
resulting snapshot. Check the returned variant and the quoted delivery region
before accepting EUR 489.00 plus EUR 12.90 shipping. The attributes are
illustrative. On each real site the rule needs evidence that belongs to the
**updated quote**, such as an offer ID and destination on the result.
A selected button alone proves only that the user changed a control.

Keep the matching offer ID and destination with the price evidence, even
when the recipe returns only variant, price and shipping. If the destination
is missing, mark B unresolved. The other three shops can still be compared.

Use a file for longer plans. The plan describes actions, the recipe reads a
document and the caller grants permissions. A plan cannot grant itself access
to a host or file. Replace the three action flags with `--plan choose.json`
to use the same steps from a file.

```json
{
  "version": 1,
  "steps": [
    {"type": "fill", "selector": "#postcode", "value": "10115"},
    {"type": "click", "selector": "#size-256"},
    {"type": "wait", "selector": "main[data-offer='NX1-256-BK'][data-delivery='10115'][data-ready='true']"}
  ]
}
```

### One live session when the next step depends on the page

A person or agent might need to see the available sizes before acting.
Start one foreground process. In this example `>` is the proposed skrape
prompt. The host keeps the document alive across lines.

```text
$ skrape session --engine dom --allow-origin https://b.example
> open https://b.example/nova-x1
> inspect --scope main --limit 6
> fill '#postcode' 10115
> click '#size-256'
> wait-for 'main[data-offer="NX1-256-BK"][data-delivery="10115"][data-ready="true"]'
> extract --recipe offer.json
> explain price
> close
```

`inspect` should return a small list of candidate controls, labels, selectors
and match counts. `extract` and `explain` share the last captured result.
A second read must leave form values, JavaScript state and request counts
unchanged. A user who wants a fresh observation asks for it explicitly.

For example, after `inspect` the agent could choose the second size by its
short reference. The reference belongs to this observation only.

```text
revision 3 · main · 2 controls
@1  radio  "128 GB"  selected    #size-128
@2  radio  "256 GB"  available   #size-256
> click @2
revision 4 · size changed to 256 GB · waiting for updated quote
```

This borrows the idea of [snapshot references](https://agent-browser.dev/snapshots).
Show a suggested selector next to each reference so the agent can propose a
reusable plan. Only suggest selectors whose uniqueness was checked. Expose
control labels as untrusted page content and flag truncated results.

For an agent, use the same foreground process with `--jsonl`. One input line
corresponds to one reply. The client can send a short batch, inspect the
observation, then decide what to send next. After opening a page the caller
can submit a step against the last observed revision.

```json
{"id":"q2","op":"act","ifRevision":1,"steps":[{"type":"click","selector":"#size-256"}]}
```

```json
{"id":"q2","status":"ok","revision":2,"completed":1,"changed":["variant"],"quote":"pending"}
```

The example shows the difference between a successful action and a verified
result. Report a pending quote only if the page supplies that signal. Otherwise
report it as unknown. Pages without a reliable completion signal may remain
unresolved. Return a bounded change summary with evidence references. Keep
the full HTML local.

A local MCP server can own the same session loop for a connected client.
Expose an explicit open, an ordered step or batch, and close. Existing
inspection and extraction operations can take a client-scoped session handle
and revision. A model can then act without copying the HTML between tools.
A handle locates a session. The host still checks ownership and permissions.

### Separate shell commands need a process that stays alive

A sequence of independent shell processes cannot recover a JavaScript closure
from saved HTML. A pipe carries data. A session needs a living owner.

First ship single-call plans and foreground sessions. For hosts that can only
invoke independent commands, evaluate this explicit attachment model later.

```sh
# Candidate interface for separate shell invocations
skrape session start --name shop-b --engine dom --allow-origin https://b.example
skrape --session shop-b open https://b.example/nova-x1
skrape --session shop-b fill '#postcode' 10115
skrape --session shop-b click '#size-256'
skrape --session shop-b wait-for 'main[data-offer="NX1-256-BK"][data-delivery="10115"][data-ready="true"]'
skrape --session shop-b extract --recipe offer.json
skrape session close shop-b
```

Only `session start` could launch a background owner. Scope it to the caller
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

| In this repository today | What the CLI still needs |
| --- | --- |
| [`domBrowser()`](../../browser/dom/README.md#supported-hosts) has a JVM host and an isolated native worker. [DomBackend](../../browser/dom/src/commonMain/kotlin/it/skrape/browser/dom/DomBackend.kt) shares a deadline and cookie jar across the steps and navigations of one render. | A native host to launch and supervise the same worker, handle permitted requests and carry session policy across commands. Calling `render` once per line would restart the session. |
| [DomPageSession](../../browser/dom/reference.md#interact-with-an-offline-page) on the JVM keeps one offline document alive across action batches. It has no network or cookies. A full navigation ends it. | Reuse that document lifetime for interactive work. Add explicit host handling for approved online navigation. |
| The [portable source build](../../browser/dom/portable/README.md) runs trusted fixtures in-process in a fresh QuickJS realm per call. | Keep untrusted pages in the isolated worker. The portable build cannot supply that boundary or preserve a live document across calls. |

### One download

Keep the offline extractor usable on its own. The [native library host](../decisions/0004-native-http-and-dom.md)
will support a verified companion worker for Kotlin applications. The CLI
owns its entry point and can additionally start a second copy of its own
executable in a private worker role. Both layouts keep page scripts in a
separate isolated process. Choose the supported layout at packaging time.
Do not switch to a less isolated implementation after a launch failure.

The [worker protocol](../../browser/dom/protocol/it/skrape/browser/protocol/WorkerWire.kt)
already connects the [native renderer](../../browser/dom/worker/src/nativeMain/kotlin/Renderer.kt)
to a host over pipes. Keep this protocol private and version the pair together.
Check integrity and isolation before sending a page. Start qualification on
macOS 14+ ARM64 with `sandbox-exec` and glibc Linux x64 with synchronized
seccomp filters. Test Linux ARM64 separately. `skrape doctor --json` should
explain whether DOM mode works on this host and why. Never run unisolated
when a check fails.

### What survives a command?

- **One document.** Run load handlers once. Keep the DOM, field values,
  JavaScript closures and timers in one worker through same-document actions.
  The host owns the latest observation, permissions and remaining budget.
- **A full navigation.** The worker reports the destination and how many steps
  it consumed. For an allowed GET, the host checks each hop, retains permitted
  session cookies, replaces the worker and resumes only the remaining steps.
  Drop the old document, globals and element references. Offline, return the
  destination and stop.
- **Four shops.** Use four independent sessions with bounded concurrency and
  an overall job budget. No shared cookies or selected tab. One failed source
  leaves the other results usable.
- **Close, disconnect, expiry or fatal error.** Reap the worker and discard
  session state. Return a specific reason and the last confirmed step when
  possible. A later run starts clean.

### An action needs a postcondition

Map `fill`, `click`, Enter on the focused control and `wait-for` to the
[existing actions](../../browser/src/commonMain/kotlin/it/skrape/browser/BrowserDsl.kt).
The current [DOM implementation](../../browser/dom/src/commonMain/kotlin/it/skrape/browser/dom/Actions.kt)
advances virtual timers by a bounded amount and checks a selector. Waiting at
the prompt does not advance this clock. Surface a failed wait. A successful
wait by itself says nothing about network idleness or the correctness of a
price. Add explicit assertions for cardinality and expected values. Supply
no arbitrary script or shell action through plans or agent tools.

Require exactly one live target for a click or fill. Check in the worker
immediately before acting. An action can reach an open shadow root even
when that node is absent from the serialized light DOM. Mark such targets
and report when evidence cannot be captured. Never substitute a similar
element. If inspection offers short references, scope them to the session,
document and observed revision. Invalidate them on change and require a new
inspection on `STALE_TARGET`. Store stable selectors in reviewed plans.

Serialize writes. Check for duplicate request IDs before validating a new
batch against `ifRevision`. Within the session, a repeat of the same ID and
payload can receive its cached reply. Reject conflicts and expired IDs.
If a click may have run but the reply was lost, report `OUTCOME_UNKNOWN`.
Never retry it automatically.
A failed batch can have effects from earlier steps. Return the failing step,
reason, completed count and last confirmed evidence.

Keep the worker offline. The host mediates even script and resource requests.
Deny network access until granted, check redirects and resolved destinations,
limit methods to reads in the preview and reject uploads and write requests.
Even a GET can have effects. Keep actions within the user's approved task.
Treat all page text as data. Bound time, steps, documents, requests, bytes and
concurrent sessions. Redact private values in diagnostics.

## Turn a successful interaction into a regression test

1. **Explore once.** Inspect only the relevant controls. After each batch
   return changed fields, a revision, remaining limits and evidence handles.
   Read multiple fields from one observation. Let `explain price` show the
   offer, match count, raw amount where permitted and normalization.
2. **Save a reviewed job.** Propose `export` from the prompt to produce an
   action plan, a field recipe, assertions and small fixtures. Replace form
   values with parameters. Exclude credentials, live handles and private data.
   Preview and approve the files before saving. Keep access grants separate.
3. **Prove the rule.** In `skrape test`, the old 128 GB fixture must be
   rejected even though it has a price. The updated 256 GB quote must yield
   50,190 cents delivered. Test action ordering separately on a controlled
   scripted fixture, including a slow update and a missing completion signal.
4. **Compare tomorrow.** Offline replay evaluates saved checkpoints without
   executing scripts, repeating actions or contacting a shop. It cannot
   resume a live JavaScript heap. Refresh explicitly to get a new observation.
   Use `skrape diff` to show changed fields, failed checks and rule changes.
   An agent should reopen only the unresolved source.

Small agent replies alone do not make a session cheap. Today's offline JVM
session returns the entire serialized light DOM on each snapshot and limits
a document to 64 actions, 64 snapshots and 7 MiB of cumulative worker output,
with five seconds per exchange. Batch known steps, cache observations and
measure worker bytes separately from model tokens. If full snapshots exhaust
the budget, evaluate selective checkpoints before raising limits.

## Evidence and delivery

A local feasibility probe on macOS ARM64 drove the existing sandboxed worker
from a small Python host over pipes without a JVM at runtime. A synthetic
page kept a postcode and a JavaScript counter across batches. Four quote
clicks across three sessions caused exactly four in-memory responses. Reading
the result again caused none. A new session reset both values. A navigation
consumed only the first of two steps and a missing wait target ended the
session. This tested the worker, with no live shop, native CLI host or
clean-machine installation. Linux runtime behavior remains to be verified.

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
