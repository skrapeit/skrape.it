# Browser and extraction roadmap

[Tracking issue #451](https://github.com/skrapeit/skrape.it/issues/451) · [Milestones](#milestones) · [Delivery order](#delivery-order) · [Starting evidence](#starting-evidence) · [Release checks](#release-checks)

A shopper selects a different size. The price element is already on the page, the suggested accessory has
its own offer and the shipping fee arrives later. A successful scrape should return the selected size,
its updated price and the right fee. A failed scrape should be reproducible without submitting the order
again. Use this example across engines, then check the same APIs against an article and a timetable.

**Start with [B01](reliability.md#b01-bound-jvm-http-threads-when-request-deadlines-vary) and
[B02](reliability.md#b02-compare-browser-correctness-and-cost-on-repeatable-local-pages).** Reproduce the
JVM thread spike and set up the browser comparison in parallel. If a separate contributor is available,
[B06](page-data.md#b06-read-canonical-urls-open-graph-and-other-page-metadata-in-common-kotlin) can start
with saved documents and
[B11](interactions.md#b11-define-compatible-capability-checks-for-new-browser-operations) can start with
a fake backend.

These are proposed changes to the Kotlin library. The
[2.0.0 release checklist](https://github.com/skrapeit/skrape.it/issues/394) and the
[CLI roadmap](https://github.com/skrapeit/skrape.it/issues/408) keep their own milestones. Each library
improvement can ship once its own checks pass. Assign versions and dates when the candidate and host
evidence are ready.

## Milestones

Milestones group work by outcome and can overlap. Open a milestone for individual estimates,
prerequisites, acceptance tests and links to the relevant code.

| Milestone | Work items | Days | Evidence needed to finish |
| --- | --- | ---: | --- |
| [M1 · Reliability and benchmarks](reliability.md) | B01–B02 | 8–14 | A repeatable offline run shows bounded thread use under changing deadlines. The report lists failures alongside timings and identifies the host, fixture revisions and engine versions. |
| [M2 · CDP and Blood Browser preview](blood-browser.md) | B03–B05 | 12–21 | A staged consumer runs a full form flow on each advertised host, including a clean install and an offline run. Publish limitations, test results and a way to return to the previous backend. |
| [M3 · Structured data and Markdown](page-data.md) | B06–B10 | 17–32 | Portable examples recover the right product variant, a schedule with merged cells and a readable article. Optional formats add no required runtime dependency to the standalone parser. |
| [M4 · Reliable browser interactions](interactions.md) | B11–B16 | 29–53 | A delayed offer, a redirect and a cancelled submit all behave as documented. A client can discover unsupported combinations before running any action. Older Remote consumers keep working. |
| [M5 · Offline browser replay](replay.md) | B17–B18 | 10–18 | With the original server stopped and outbound traffic disabled, a fresh isolated worker reproduces the example or reports a precise mismatch. Exported fixtures pass a privacy review. |
| [M6 · Worker efficiency and visual output](scale-and-output.md) | B19–B22 | 19–38 | Publish comparable measurements, a worker strategy decision and an explicit support matrix for optional outputs. Verify isolation, one render per job and rollback on the supported hosts. |

## Delivery order

Use this order when one maintainer is available. P0 addresses reliability, P1 covers the first useful
integrations, P2 expands use cases and P3 follows the profiling results. Prerequisites are listed with each
work item.

| Review point | Priority | Work in order | Days | Demonstration |
| --- | --- | --- | ---: | --- |
| 1. Stabilize the baseline | P0 | [B01](reliability.md#b01-bound-jvm-http-threads-when-request-deadlines-vary) → [B02](reliability.md#b02-compare-browser-correctness-and-cost-on-repeatable-local-pages) | 8–14 | Reproduce the thread spike on the current master branch and publish a comparable run with failure counts. |
| 2. Check browser compatibility | P1 | [B03](blood-browser.md#b03-find-and-click-targets-inside-open-shadow-roots-over-cdp) → [B04](blood-browser.md#b04-qualify-a-supplied-blood-browser-executable-against-the-cdp-contract) → [B11](interactions.md#b11-define-compatible-capability-checks-for-new-browser-operations) → [B12](interactions.md#b12-wait-for-text-counts-attributes-and-visibility-after-a-page-changes) | 16–28 | Select a variant, wait for the new price and run the same flow through a supplied Blood executable. |
| 3. Deliver the first integrations | P1 | [B05](blood-browser.md#b05-ship-an-optional-blood-browser-adapter-for-the-jvm) → [B06](page-data.md#b06-read-canonical-urls-open-graph-and-other-page-metadata-in-common-kotlin) → [B07](page-data.md#b07-expose-json-ld-blocks-and-optional-typed-decoding) → [B13](interactions.md#b13-read-a-bounded-javascript-result-from-the-live-page) | 16–29 | A staged JVM consumer can choose Blood. A shared extractor can choose an offer from structured data or read a computed result. |
| 4. Extract richer content | P2 | [B08](page-data.md#b08-extract-html-tables-as-stable-rows-with-named-columns) → [B09](page-data.md#b09-convert-a-selected-document-or-subtree-to-markdown) → [B10](page-data.md#b10-identify-the-main-article-and-explain-ambiguous-selections) → [B14](interactions.md#b14-select-options-toggle-controls-scroll-and-hover-with-explicit-semantics) | 16–30 | Read a timetable and a clean article. Select a size and reveal more products with supported actions. |
| 5. Repeat dynamic workflows | P2 | [B15](interactions.md#b15-wait-for-the-intended-navigation-or-response-without-missing-fast-events) → [B16](interactions.md#b16-support-controlled-uploads-and-downloads-on-capable-backends) → [B17](replay.md#b17-record-bounded-get-fixtures-at-the-dombrowser-transport-boundary) → [B18](replay.md#b18-replay-a-recorded-javascript-page-with-external-networking-disabled) | 20–37 | Observe a fast response, transfer a file under explicit limits and reproduce a saved GET chain with the server offline. |
| 6. Measure and qualify | P3 | [B19](scale-and-output.md#b19-profile-rendering-stages-and-control-optional-resource-loads) → [B20](scale-and-output.md#b20-evaluate-prestarted-dom-workers-without-weakening-document-isolation) → [B21](scale-and-output.md#b21-capture-a-screenshot-or-pdf-alongside-the-selected-html) → [B22](scale-and-output.md#b22-publish-the-verified-browser-and-extraction-support-matrix) | 19–38 | Decide which worker improvements to ship and publish verified output and platform support. |

**Capacity assumption.** The 22 items total 95–176 engineering days. At four focused days a week, one
maintainer would need roughly 24–44 working weeks. The first three review points account for 40–71 days.
These initial estimates include implementation, fixtures and documentation. They exclude calendar delays
for reviews, upstream fixes and host access. Re-estimate after the baseline and after each demonstration.

### Work that can run in parallel

For a single contributor, follow the table above. With several contributors, assign one to the
browser host and one to extraction or actions. Only the arrows below are dependencies.
A delivery review can accept a documented decision to defer an unsafe experiment.

```mermaid
flowchart LR
    B01["B01 HTTP threads"] --> B19["B19 Resource costs"]
    B02["B02 Benchmarks"] --> B19
    B19 --> B20["B20 Worker isolation"]
    B02 --> B04["B04 Blood qualification"]
    B03["B03 Shadow DOM"] --> B04
    B04 --> B05["B05 JVM adapter"]
    B06["B06 Metadata"] --> B07["B07 JSON-LD"]
    B09["B09 Markdown"] --> B10["B10 Article selection"]
    B11["B11 Browser contracts"] --> B12["B12 Value waits"]
    B12 --> B15["B15 Response waits"]
    B11 --> B15
    B11 --> B13["B13 Script results"]
    B11 --> B14["B14 Controls"]
    B11 --> B16["B16 File transfers"]
    B11 --> B21["B21 PNG and PDF"]
    B17["B17 Record"] --> B18["B18 Offline replay"]
    B05 & B07 & B10 & B13 & B14 & B15 & B16 & B18 & B20 & B21 --> B22["B22 Support matrix"]
    B08["B08 Tables"] --> B22
```

**First independent releases.** The HTTP fix can ship once its own regression tests pass. Metadata
and tables can ship without a browser dependency. A supplied executable can be documented after
B04, before the optional managed adapter. Each new browser operation needs the compatibility
decision in B11. B22 collects the evidence across releases.

### First two pull requests

1. **HTTP lifetime.** Start [B01](reliability.md#b01-bound-jvm-http-threads-when-request-deadlines-vary)
   with a deterministic regression test that counts client and executor creation. Check the current
   default client, deadlines per resource and the proxy path. Verify that cancellation and the existing
   protection against retrying writes survive the fix.
2. **Comparison harness.** Start
   [B02](reliability.md#b02-compare-browser-correctness-and-cost-on-repeatable-local-pages) by extending
   the [browser PoC](../../examples/browser-poc/README.md). Run a small local correctness suite first.
   Add the pinned [TodoMVC scenarios](../../browser/dom/reference.md#adapters-and-testing) and a separate
   performance run. Rebaseline after the HTTP fix.

### Dependencies across projects

| Existing work | Library responsibility | Integration boundary |
| --- | --- | --- |
| [CLI inspection #415](https://github.com/skrapeit/skrape.it/issues/415) and [four-shop example #418](https://github.com/skrapeit/skrape.it/issues/418) | [B06](page-data.md#b06-read-canonical-urls-open-graph-and-other-page-metadata-in-common-kotlin), [B07](page-data.md#b07-expose-json-ld-blocks-and-optional-typed-decoding), [B08](page-data.md#b08-extract-html-tables-as-stable-rows-with-named-columns) | Share structured-data, conflict and table fixtures. Keep ranking and shopping rules in the consumer. |
| [External captures #417](https://github.com/skrapeit/skrape.it/issues/417) and [CLI actions #427](https://github.com/skrapeit/skrape.it/issues/427) | [B04](blood-browser.md#b04-qualify-a-supplied-blood-browser-executable-against-the-cdp-contract), [B11](interactions.md#b11-define-compatible-capability-checks-for-new-browser-operations), [B12](interactions.md#b12-wait-for-text-counts-attributes-and-visibility-after-a-page-changes), [B14](interactions.md#b14-select-options-toggle-controls-scroll-and-hover-with-explicit-semantics) | Share supported postconditions and capture metadata. A JVM adapter does not require the native CLI to bundle the engine or expose arbitrary scripts. |
| [CLI replay #413](https://github.com/skrapeit/skrape.it/issues/413) and [fixture checks #429](https://github.com/skrapeit/skrape.it/issues/429) | [B17](replay.md#b17-record-bounded-get-fixtures-at-the-dombrowser-transport-boundary), [B18](replay.md#b18-replay-a-recorded-javascript-page-with-external-networking-disabled) | The CLI can inspect saved data without running page scripts. Browser replay executes approved scripts against a sealed recording. |
| [Native library qualification #440](https://github.com/skrapeit/skrape.it/issues/440) and [CLI worker #426](https://github.com/skrapeit/skrape.it/issues/426) | [B19](scale-and-output.md#b19-profile-rendering-stages-and-control-optional-resource-loads), [B20](scale-and-output.md#b20-evaluate-prestarted-dom-workers-without-weakening-document-isolation) | Reuse existing isolation and lifecycle checks. Keep process management in the host adapter and qualify each supported target. |

## Starting evidence

The exploratory run on 28 December 2026 used skrape{it}
[`baf2bda2`](https://github.com/skrapeit/skrape.it/commit/baf2bda2355c4f77a20ae67b504a37039b7c2ee9),
[Blood Browser 0.1.12](https://github.com/context-dot-dev/blood-browser/releases/tag/v0.1.12), Linux
ARM64, Temurin 21, local fixtures and no external network. Repeat it against the implementation branch
before making support claims.

| Observation | What to verify next |
| --- | --- |
| The seven browser scenarios passed via both CDP and Playwright. The proxy suite passed 8/8 via CDP and 7/8 via Playwright. | [B04](blood-browser.md#b04-qualify-a-supplied-blood-browser-executable-against-the-cdp-contract) should isolate the authenticated proxy plus custom header case that produced an invalid interception ID. |
| In the first TodoMVC run domBrowser and Blood through Playwright completed 13/13 apps. Blood through direct CDP completed 11/13. A temporary open-shadow-root change reached 13/13. | [B03](blood-browser.md#b03-find-and-click-targets-inside-open-shadow-roots-over-cdp) should cover Lit and Web Components, then verify ordinary Chromium clicks and covered targets. |
| On 11 shared apps, six measured rounds after warm-up gave 156 ms median for domBrowser and 67 ms for Blood over CDP. Some later runs observed stale counts. | [B02](reliability.md#b02-compare-browser-correctness-and-cost-on-repeatable-local-pages) should measure full workflows with matched end conditions. [B12](interactions.md#b12-wait-for-text-counts-attributes-and-visibility-after-a-page-changes) should reproduce the counter test where 38/40 immediate checks and 40/40 checks after waiting passed. |
| A constrained run reached its 160-task limit. With more headroom the JVM had 314 threads with the skrape prefix after six rounds. A separate idle check returned to zero after 65 seconds. | [B01](reliability.md#b01-bound-jvm-http-threads-when-request-deadlines-vary) should test the transient peak. An experimental dispatcher per default client kept the count at one in a sequential rerun. Check concurrent behavior before adoption. |

## Release checks

- Start shared behavior in `commonMain` and `commonTest`. Run engine and process tests on actual
  supported hosts. Keep platform-specific code in its adapter. Document untested host and feature
  combinations.
- Use JDK 25 for Gradle, run affected module tests and `./gradlew check`. For public changes follow the
  [ABI and consumer checks](../../CONTRIBUTE.md#reviewing-public-api-changes), including
  `./gradlew checkKotlinAbi`, source compatibility and staged Gradle, Maven and KMP consumers.
- Update the [engine guide](../2.0/browser.md), [extractor guide](../2.0/extractors.md), package list and
  [migration guide](../2.0/migration.md) with the implementation. Preserve the
  [1.x archive](https://github.com/skrapeit/skrapeit-docs). Keep experimental coordinates out of released
  installation instructions.
- Require explicit backend selection. Never replay a form submission after timeout, cancellation or an
  unavailable capability. Exercise failure paths and count requests. A shared hosted service needs a
  separate review of isolation, network access and sensitive outputs.

## Scope limits

Keep the typed Kotlin extractor usable across saved pages, HTTP and browsers. Use capable backends for
visual output. A new JavaScript engine, a complete CSS painter and a Playwright-compatible server for
domBrowser are outside this plan. Keep engine selection explicit and preserve the existing security
boundaries.
