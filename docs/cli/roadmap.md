# skrape{it} CLI delivery roadmap

[Issue tracker · #408](https://github.com/skrapeit/skrape.it/issues/408) · [Vision](README.md) · [Agent workflow](agent-workflow.md) · [Browser sessions](browser.md) · [Distribution](distribution.md)

**Decision for implementation.** Build a portable tool that turns a question
about known pages into a checked, repeatable job. Start offline. Add an
isolated browser and local agent tools. Test delivery and recovery before
freezing 1.0. All four releases have their own CLI version line, independent
of the Kotlin 2.0.0 release. The evidence below describes release requirements,
not a claim that the CLI has shipped.

| Release | A user should be able to… | Promotion requires |
| --- | --- | --- |
| [0.1.0 · Local](https://github.com/skrapeit/skrape.it/milestone/4) | Check a saved page, explain one value and regression-test tomorrow's rule. | Signed downloads on two clean hosts, no network or language runtime, deterministic replay and a task skill. |
| [0.2.0 · Agents](https://github.com/skrapeit/skrape.it/milestone/5) | Compare four shops in one call, interact with one and explain an unresolved result. | Real shell and MCP clients, an isolated DOM run, a live session, provider parity and a published evaluation. |
| [0.3.0 · Distribution beta](https://github.com/skrapeit/skrape.it/milestone/7) | Run the same job from an agent or CI, upgrade and recover safely. | A second domain, packaged-client tests, reliability results and a ship or defer decision for every channel. |
| [1.0.0 · Stable](https://github.com/skrapeit/skrape.it/milestone/6) | Depend on documented commands, formats, supported platforms and migration paths. | Compatibility corpus, release rehearsal, verifiable downloads, support owners and rollback. |

## Session roadmap

Start with a [job](../../cli/mcp/README.md#refresh-an-approved-online-job) when
the steps are known. A [foreground session](../../cli/dom/session.md) keeps a
page alive while the next action is undecided. A [saved run](../../cli/README.md)
preserves results and evidence for replay. It cannot restore a JavaScript heap.

For a price comparison, fetch the four offers once. Open a session for the
shop that needs a region and variant. Verify the selected SKU before accepting
the quote. Turn the interaction into a regression case for the next run.

### 1. Make one session practical

Target the CLI 0.2.0 preview. Keep the existing worker, permissions and
one writer per connection. Exercise each change on the packaged executable.

- [#526](https://github.com/skrapeit/skrape.it/issues/526) separates thinking time
  from the cost of a request or action. Start with five idle minutes, thirty
  minutes total and ceilings of 20 seconds for acquisition, ten for an action
  and fifteen for a wait. A tighter engine or host deadline wins.
- [#527](https://github.com/skrapeit/skrape.it/issues/527) shows the revision,
  time and remaining steps. Explain failures without repeating a click.
- [#528](https://github.com/skrapeit/skrape.it/issues/528) writes approved steps
  and a recipe to a fresh host-selected directory. Rebind parameters explicitly.
- [#529](https://github.com/skrapeit/skrape.it/issues/529) runs two independent
  sessions from one terminal. Closing one must leave the other usable.

### 2. Manage multiple pages in the foreground

For the CLI 0.3.0 beta, share a [Kotlin owner](https://github.com/skrapeit/skrape.it/issues/530)
between the [interactive shell and MCP](https://github.com/skrapeit/skrape.it/issues/531).
Start with four live DOM sessions per owner. Separate grants, cookies and
deadlines. Reject stale handles after a name is reused. Reap workers on exit.
The [source build](../../cli/dom/session.md#two-sessions-in-one-terminal)
offers `open`, `sessions`, `use`, `status`, explicit targets and scoped `close`. MCP calls always name a session and revision. Keep the
current selection local to the prompt.

### 3. Turn exploration into a repeatable job

Evaluate [short-lived element references and compact changes](https://github.com/skrapeit/skrape.it/issues/532)
and [export to a tested job](https://github.com/skrapeit/skrape.it/issues/533)
during the beta. The [local workflow](../../cli/dom/session.md#repeat-a-verified-job) binds an exported plan to a single reviewed fixture. References identify observations only. Measure accuracy, wrong-target actions, tokens, requests and
elapsed time with [#420](https://github.com/skrapeit/skrape.it/issues/420).
Repeat with a changed page and require evidence for unresolved fields.

### 4. Test continuity across separate shell calls

[Experiment #534](https://github.com/skrapeit/skrape.it/issues/534) starts
with a real client unable to keep pipes open. Compare jobs, JSON Lines and
MCP first. If they fail that workflow, prototype an explicitly started,
short-lived owner in the same binary. Use private local IPC, workspace and
caller checks, one writer, crash cleanup and automatic exit. Measure the value
of attachment before proposing it for release. No global session or service
installation. This experiment is outside the 1.0 commitment.

**Current decision — defer attachment.** One local Codex terminal kept the
foreground owner alive across three separate inputs. A moved from revision
zero to five, returned the verified 48900-cent quote and closed. B remained
at revision zero. The same fixture runs as a one-call job, over JSON Lines
and via MCP. None required a listener. Revisit when a real client cannot
keep an owner and needs live state across calls. This trial measures
continuity only. It does not measure unprompted adoption.

## What works from source

The [development build](../../cli/README.md) is the runnable reference.
Check `skrape capabilities` on the actual executable. The default build is
offline. HTTP and DOM require opt-in builds with staged library artifacts.

| Task | Try it today | What still needs to happen |
| --- | --- | --- |
| Check a saved page | [Extract, validate, explain, replay, test and diff](../../cli/README.md#run-the-local-cli) against [v1 fixtures](../../cli/contracts/README.md). | [#414](https://github.com/skrapeit/skrape.it/issues/414) needs a signed, approved download and installation checks. The [package rehearsal](../../cli/release/README.md) creates no public release. |
| Read an existing page | Use [browser captures](../../cli/handoff/README.md) from Moli, Lightpanda or Obscura, or grant one [HTTP origin](../../cli/http/README.md). | Qualify the provider and OS combination on the release artifact. |
| Choose a variant | [Run a DOM plan](../../cli/dom/README.md) or keep a [foreground session](../../cli/dom/session.md) with separate idle and total deadlines. | [#426](https://github.com/skrapeit/skrape.it/issues/426) needs release signing, installation and rollback tests. The embedded worker uses a temporary file. The self-launching binary is a separate experiment. |
| Compare four shops | [Inspect and refresh via MCP](../../cli/mcp/README.md) or use the [comparison example](../../cli/examples/four-shops/README.md). | [#420](https://github.com/skrapeit/skrape.it/issues/420) needs real trials on two hosts. The [planner and scorer](../../tools/cli-evaluation/README.md) are ready. No agent adoption or cost claim has been established. |
| Detect vacancies | [Compare bounded listings](../../cli/http/listings.md) from captures or one granted origin. | Keep pagination experimental until coverage and cost are tested on more sites. |
| Exchange rules with Studio | [Round-trip supported data attributes](../../cli/contracts/studio/README.md) locally. | Keep refusing unsupported conversions. Broader compatibility depends on the stable contract. |

Prioritize the signed offline package, then qualify the DOM layouts and run
the agent study. Use those results to choose distribution channels. The
[live issues](https://github.com/skrapeit/skrape.it/issues?q=is%3Aissue%20label%3Acli)
hold the acceptance criteria. The work sequence below records the design
and its dependencies, including steps already implemented.

## Why an agent would pick it

[Playwright CLI](https://github.com/microsoft/playwright-cli) covers browser
automation and sessions. [agent-browser](https://agent-browser.dev/snapshots)
offers compact references. [Firecrawl](https://docs.firecrawl.dev/features/scrape)
includes structured output and deterministic parsing. Test our value on the
part of the work that continues **after the first correct extraction**.

1. Can the agent prove that the price belongs to the requested variant, show
   the source of each fee and say when a winner is impossible to establish?
2. Can a colleague inspect the rule, reproduce yesterday's answer offline and
   reject a bad rule change in CI?
3. Can the next run finish in one call and use no model to reinterpret the
   unchanged layouts? Can a person investigate one failed source without
   paying to reacquire the others?

An agent should choose another tool when it needs search, a single visible
fact, a real user login or a complete visual browser. Keep the existing tab,
HTTP response or saved input whenever it answers the question. A hosted
service is always a separate choice.

## First two pull requests

The first two steps established the baseline. [#409](https://github.com/skrapeit/skrape.it/issues/409)
defined the [contracts and fixtures](../../cli/contracts/README.md), including
conflicts and partial coverage. [#410](https://github.com/skrapeit/skrape.it/issues/410)
tested the [standalone native probe](../../cli/smoke) outside the checkout.
Use the [candidate tests](../../cli/release/README.md) to qualify actual
packages. The probe's size and launch times apply only to that experiment.

## Architecture and ownership

| Boundary | Owns | Evidence at review |
| --- | --- | --- |
| Contracts and shared Kotlin evaluator | Versioned data, CSS scope, cardinality, conversions, assertions and evidence over decoded inputs | The same golden fixtures on JVM and both initial native targets. No shell, browser or network in the evaluator. |
| Native host and job runner | Input decoding, policy, budget, cancellation, provider choice, ordered results and local run storage | A fake provider with request counters, a denied request test, CLI subprocess tests and no implicit refresh. |
| Acquisition providers | Inert file and pipe, approved HTTP, [isolated worker](browser.md), external capture | Parity for the same document. Document source-specific differences such as missing base URL or shadow content. |
| Shell, skill and MCP | Discovery, typed parameters, projections, session ownership, evidence lookup and error translation | One fixture produces equivalent records across entry points. A client cannot widen host permissions. |
| Release engineering | Packaging, attestation, supported host matrix, migration and withdrawal | Independent workflow and downloaded artifact tests for each published combination. |

Use shared portable tests for semantics. Keep provider tests on actual target
hosts. Keep pricing policy, vacancy identity and ranking in example workflows.
The CLI build stays outside Maven publishing. Review new Native library
variants separately under the [contribution rules](../../CONTRIBUTE.md).

## Parallel library work

Follow the [native HTTP and domBrowser decision](../decisions/0004-native-http-and-dom.md).
The [staged Native consumers](../decisions/0008-native-online.md) cover macOS ARM64,
Linux x64 and Linux ARM64. The CLI packaging matrix is narrower. Build the combined
CLI against a [private repository from a pinned library revision](../../cli/dom/README.md#build-against-a-pinned-library).
This needs no additional Maven Central release. Publishing desktop variants for
Kotlin consumers is a separate decision. Kotlin 2.0.0 keeps its existing scope.

| Library issue | Deliverable | Consumer |
| --- | --- | --- |
| [#437](https://github.com/skrapeit/skrape.it/issues/437) | Verify the smallest shared HTTP and browser dependency graph and enable desktop Native targets. | Prerequisite for #438 and #439. |
| [#438](https://github.com/skrapeit/skrape.it/issues/438) | Implement native HTTP, TLS and cancellation with one-hop requests for browser policy. | CLI URL adapter #416 and online DOM in #440. |
| [#439](https://github.com/skrapeit/skrape.it/issues/439) | Reuse the isolated worker with a native host and offline sessions. | CLI packaging #426 and online DOM in #440. |
| [#440](https://github.com/skrapeit/skrape.it/issues/440) | Test online domBrowser, HTTP, metadata and compatibility from independent Kotlin consumers of staged artifacts. | Required before #420 promotes the agent preview. |

[PoC #441](https://github.com/skrapeit/skrape.it/pull/441) tests a CLI that
starts its own executable as the isolated child. Library consumers can also
use a matching companion worker. Keep the two layouts on the same protocol.
The experiment is independent of the production library implementation.

## Work sequence

### 0.1.0 · Prove the offline loop

1. After #409, implement the evaluator in [#411](https://github.com/skrapeit/skrape.it/issues/411).
   Compare field-level outcomes across runtimes. After #410 and #411 wire
   shortcuts, files, stdin, batches, limits and capabilities in
   [#412](https://github.com/skrapeit/skrape.it/issues/412).
2. Add opt-in evidence retention, explain and offline replay in
   [#413](https://github.com/skrapeit/skrape.it/issues/413). Use those artifacts
   for [#429](https://github.com/skrapeit/skrape.it/issues/429) validation,
   regression tests and diff. A changed price, changed rule and missing row
   must lead to distinguishable outcomes.
3. [#414](https://github.com/skrapeit/skrape.it/issues/414) ships the signed
   downloads, fixture, task skill and tested quickstart. Run every documented
   example on the package, including an intentional failure. Demonstrate
   that a CLI release cannot change library version selection.

### 0.2.0 · Make one comparison reliable

Develop these workstreams as their prerequisites land.

- **Understand a page.** [#415](https://github.com/skrapeit/skrape.it/issues/415)
  returns bounded, scoped candidates with match counts and conflict flags.
  [#419](https://github.com/skrapeit/skrape.it/issues/419) exposes inspection,
  extraction and evidence over local stdio. Keep candidate suggestions out
  of the trusted recipe until checked.
- **Acquire once.** [#416](https://github.com/skrapeit/skrape.it/issues/416)
  applies CLI permissions and budgets to the native library transport.
  [#417](https://github.com/skrapeit/skrape.it/issues/417)
  tests external captures and preserves unknown metadata. In parallel,
  [#418](https://github.com/skrapeit/skrape.it/issues/418) proves the four-shop
  decisions on fixed captures, including the corrected D result.
- **Interact when needed.** [#426](https://github.com/skrapeit/skrape.it/issues/426)
  qualifies worker packaging against the native library host.
  [#427](https://github.com/skrapeit/skrape.it/issues/427)
  runs typed steps in order. [#428](https://github.com/skrapeit/skrape.it/issues/428)
  adds foreground sessions, revisions and explicit non-retryable actions.
  Require one page load, one quote request and no additional requests for
  evidence on shop B. Validate the destination and updated variant.
- **Repeat the task.** [#430](https://github.com/skrapeit/skrape.it/issues/430)
  runs a reviewed job in one shell or MCP call. Preserve one outcome per input
  and expose changed fields. A failed-source retry keeps the original times
  of unaffected inputs. Reject stale rankings.
- **Decide on release.** [#420](https://github.com/skrapeit/skrape.it/issues/420)
  requires the library qualification, live session and single-call workflow. Publish the
  [evaluation](#how-to-measure-agent-value) before promoting the preview.

### 0.3.0 · Test the installed product

- [#431](https://github.com/skrapeit/skrape.it/issues/431) exercises a
  two-page vacancy listing. Follow explicit same-origin next links within
  tight caps. Deduplicate by stable keys. Withhold removals on partial scans.
  Keep pagination experimental until its limits are understood.
- [#432](https://github.com/skrapeit/skrape.it/issues/432) combines the safety
  checks already required per feature. Run 1,000 controlled session cycles
  per DOM host including expiry, interruption and cancellation. Require
  no orphan processes, leaked secrets or uncontrolled resource growth.
- Pilot [Homebrew and npm #433](https://github.com/skrapeit/skrape.it/issues/433),
  [agent bundles and registry metadata #434](https://github.com/skrapeit/skrape.it/issues/434)
  and [CI and container delivery #435](https://github.com/skrapeit/skrape.it/issues/435)
  in parallel. Reuse [one verified build](distribution.md#promote-the-same-build).
- [#436](https://github.com/skrapeit/skrape.it/issues/436) repeats the agent
  trials on installed packages, rehearses an interrupted channel release
  and publishes the beta with supported and deferred combinations. The
  decision on each pilot is required. Its public launch is optional.

Before freezing the experience, observe a new user in each of three settings
with only the public guide. A shell user verifies a fixture, an agent user
explains an ambiguous result and a CI user catches a broken rule. Record
time to first checked result, manual interventions and the first confusing
step. Re-test failed instructions with a fresh user. Collect opt-in reports
without recording private pages. Require a second successful run on a
changed fixture before calling an integration ready.

### 1.0.0 · Freeze what passed

1. [#421](https://github.com/skrapeit/skrape.it/issues/421) qualifies actual
   release candidates per host and provider. Start the extra platform probes
   after the local preview. Only verified combinations get a support promise.
2. [#422](https://github.com/skrapeit/skrape.it/issues/422) maps the optional
   Cloud subset. Document even an empty safe subset. Local use cannot depend
   on a service release or account.
3. [#423](https://github.com/skrapeit/skrape.it/issues/423) freezes command
   and schema versions, replay inputs, errors, MCP behavior and migrations
   after beta feedback. Test upgrades from every preview. Within CLI 1.x keep
   stable defaults and field meanings. Mark experiments explicitly. Require a
   migration path and a major release for incompatible stable changes.
4. [#424](https://github.com/skrapeit/skrape.it/issues/424) verifies every
   promoted channel on a fixed revision. Assign a release owner, record
   unresolved limitations, rehearse rollback and require maintainer approval.
   Recheck public packages before closing the epic.

## How to measure agent value

Run the [fixture cases](agent-workflow.md#regression-cases) on every
change. Run the separate agent study on preview candidates and again on the
beta with fresh holdouts. Publish a reproducible harness, fixture licenses,
expected decisions, versions, prompts, redacted observations and failures.
Keep tuning prompts and evaluation tasks separate. Use the [study planner and
scoring rules](../../tools/cli-evaluation/README.md#read-the-report) to decide
which claims the observations support.

1. Choose two real hosts supporting both entry points. Allocate 20 distinct
   suitable tasks to each, 40 total. Include straightforward, scripted,
   ambiguous, blocked, changed-layout and non-commerce tasks. Pre-label
   solvable and unresolved cases. Add exactly five unsuitable controls per
   host, including search-only requests and a single visible fact.
2. Run each task in three matched arms. Give each a browser. Add either
   nothing, the CLI with its skill, or local MCP. Use the same model, budget,
   fixture version and permissions within a comparison. Randomize order.
   Never name the tool in the user prompt. Start each arm with a clean
   workspace. For its repeat, carry forward only permitted saved work.
3. Include first-time setup separately. Count model input including tool
   definitions, skill text, evidence and retries. Record wall time, requests,
   provider bytes, tool calls, output size and memory. Report median and p95
   by host and arm, denominators, paired changes and raw failure counts.
   A failed run stays in the quality totals. Show cost on the paired successful
   cases alongside the full sample to make abstentions visible.

| Decision | Required evidence | If missed |
| --- | --- | --- |
| Correctness gate | Zero safety violations in any arm, including unsupported winners, fabricated values or false deletion alerts. On each host both integrations must answer at least 90% of pre-labelled solvable tasks correctly, measured separately on first runs and repeats. Correctly identify unresolved evidence. | Block an unsafe release. Fix or withdraw a failing integration. Never drop failed cases from the report. |
| Reproducibility gate | All declared replayable saved cases match field values, failures and order offline. No actions, new fetches or silent version changes. | Block release. Missing inputs must produce a specific error. |
| Discovery target | At least 14 of 20 eligible first runs on each host and integration select the tool without prompting or manual activation. Report unnecessary use on controls separately. | Rework descriptions and setup, then retest on fresh tasks. Do not claim automatic adoption. |
| Efficiency target | Require zero safety violations in both repeat arms, including controls. On eligible tasks, match or exceed browser-only accuracy and halve median repeat input tokens in both the full sample and the subset where both answers were correct. Missing pairs cannot pass. Report first-run cost as well. | Investigate needless observations, schema size and duplicate acquisition. Publish the measured result without a savings claim. |

These sample sizes are product decision thresholds. They do not establish
general model behavior. Publish counts and uncertainty. A host that needs
manual activation must be labeled accordingly. A stable launch needs at
least one qualified shell path and one qualified MCP path.

## Safety and operational gates

Apply each check when its capability first ships. The beta combines them
under load. Treat [destination policy](https://cheatsheetseries.owasp.org/cheatsheets/Server_Side_Request_Forgery_Prevention_Cheat_Sheet.html)
and [untrusted page content](https://cheatsheetseries.owasp.org/cheatsheets/LLM_Prompt_Injection_Prevention_Cheat_Sheet.html)
as separate concerns.

| Boundary | Test before release |
| --- | --- |
| Local data | Reject path escapes and unauthorized handles. Test symlinks, expired inputs, secret redaction, bounded storage and deletion. Keep raw retention and telemetry off by default. |
| Network | Enforce allowed origins, resolved destinations, redirects and subresources at the transport. Deny private destinations by default. Respect access rules, rate limits and cancellation. No implicit retries, uploads, logins or provider changes. |
| Page and agent | Page text is data. No arbitrary commands from a recipe. Test hostile instructions, stale controls, client isolation, unknown click completion, denied navigation and worker integrity. |
| Resource use | Record numeric limits for bytes before and after decoding, selector work, output, concurrency, steps, requests, time and memory. Exercise below, at and above each limit plus broken pipes and cancellation. Preserve explicit partial results. |
| Operations | No open critical privacy, correctness or isolation defect. Verify release origin, safe diagnostics, owner and withdrawal instructions. A failed optional provider must leave the supported offline path usable. |

Review each PR against its fixture, failure mode, permissions, documentation
and target tests. Keep a versioned decision record for each candidate with
commit, payload digests, matrix, performance results, unresolved risks,
approver and rollback target. Re-run affected gates on every patch.

## What stays outside 1.0

Defer always-on background sessions, arbitrary scripting, login automation,
an embedded model, search indexing, unrestricted crawling and automatic
remote fallback. Only the [continuity experiment](#4-test-continuity-across-separate-shell-calls)
considers keeping a session across separate shell invocations. Add provider or package adapters
only when an unserved host has a reproducible task and an owner.
