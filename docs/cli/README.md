# skrape{it} CLI product vision

**Proposal · [Epic #408](https://github.com/skrapeit/skrape.it/issues/408) · Independent of the Kotlin 2.0.0 release**

Turn a one-off web search into an extraction you can check, repeat and share.
A person or an agent should be able to ask where a value came from, inspect the
evidence and run the same rule tomorrow without asking a model to interpret
every page again.

The working command name is `skrape`. The commands, recipe format and tools below
are design examples. There is no CLI release yet. The [Kotlin library](../../README.md)
and [Cloud MCP tools](https://docs.skrape.it/mcp) are separate ways to use skrape{it} today.

For pages that need interaction, the [bundled browser and session design](browser.md)
shows how to choose a variant, wait for an updated quote and extract it without
installing another browser. A person or agent can explore a page step by step
and save the successful sequence as a tested job.

### When would an agent reach for skrape{it}?

Browsers can already return HTML or structured data. The reason to add
skrape{it} is that the **same checked recipe** can run on a browser capture,
a saved fixture and tomorrow's input. A developer can review the rule in a
diff, an agent can ask for the evidence behind one field, and a team can
test a change without making a live request. None of those steps should
require a particular browser or programming language.

## Start with one question

> Compare the delivered price of a new black 256 GB Nova X1 across shops A, B,
> C and D for delivery to Berlin. Which one should I look at first?

The shops and prices are fictional. Assume one unit, tax included and prices in EUR.
If the user provides only shop names, the agent uses its search or browser tools to
locate the pages. If the variant or delivery region would change the answer, it
asks for that detail. A browser can pass along a page it already has open.

| Source | What the page contains | What the comparison can say |
| --- | --- | --- |
| A | EUR 499.00, free delivery and a EUR 9.99 accessory outside the offer | EUR 499.00 delivered. The accessory belongs to a different item. |
| B | A script updates the offer to EUR 489.00 plus EUR 12.90 shipping after the user selects 256 GB and enters the postcode. | EUR 501.90 delivered once the quote matches the requested variant and destination. The initial price belongs to a different variant. |
| C | EUR 449.00 for the 128 GB variant | Exclude it and explain the mismatch. |
| D | EUR 469.00 and EUR 519.00 both match the current price rule | Keep both references. Leave the offer unresolved. |

A useful answer would be short.

> A has the lowest confirmed total at EUR 499.00 including shipping. B costs
> EUR 2.90 more. C lists the smaller model. D could be cheaper, but I found
> two prices and could not establish which one applies.

The answer links to the sources and gives the observation time when known.
If the user asks about D, the agent can retrieve the two field references.
If a later capture confirms EUR 469.00 plus EUR 4.90 delivery, D becomes the
least expensive confirmed offer at EUR 473.90. The original answer remains
checkable against the original documents.

### The second run matters as much as the first

The next request might be “Check again tomorrow and let me know when it drops
below EUR 450.” A scheduler can run the saved comparison. A successful run
requires no model call to interpret an unchanged layout. If a shop changes,
the agent can inspect that source alone. A missing price must never trigger
a bargain alert.

Keep the recipe and small fixtures together in version control. Test a revised
rule against both old and new captures before accepting it. Running the new
rule on the old capture helps distinguish a price change from a rule change.

## Who does what

- **The person or agent** defines the question, chooses sources and checks
  whether the result answers the question. It can propose a recipe from a
  short list of candidate fields and match counts.
- **The source provider** supplies saved HTML, an HTTP response or a rendered
  document. Use an existing capture when it represents the requested state.
  When interaction is needed, explicitly request the bundled DOM engine and
  run the approved actions in one session.
- **skrape{it}** applies explicit extraction rules, checks them and returns
  small, structured results with references to the source. It can report why
  a value is missing or ambiguous.
- **The comparison** applies domain rules. Match product identifiers and
  variant, condition, quantity, availability, currency and applicable fees.
  Seller-specific SKUs need an explicit mapping. Compare precise amounts
  in minor units. Unknown shipping cannot be treated as free.

The general-purpose evaluator owns rows, fields, cardinality, conversions,
validation and evidence. Product identity and ranking belong in the reference
workflow. The same evaluator should handle job boards, cinema schedules and
software releases. A single headline in a page that is already open may be
easier to read with the browser alone.

## From one field to a repeatable job

The first useful command should fit on one line. The shortcut and an equivalent
recipe must use the same semantics.

```sh
# Proposed CLI syntax
./skrape extract - --css 'main .now' --attr data-eur-cents --one < shop-a.html
./skrape inspect shop-d.html --limit 5
./skrape extract - --recipe shop-b.json < rendered-b.html
./skrape run comparison.json --save ./first
./skrape replay ./first --offline
./skrape run comparison.json --refresh --save ./second
```

A browser can supply the document through a pipe. For example, the proposed
command could consume [Lightpanda's HTML output](https://lightpanda.io/docs/run-locally/commands).

```sh
# Proposed integration in a shell with pipefail support
set -o pipefail
lightpanda fetch --dump html --wait-selector 'main .now' "$URL" |
  ./skrape extract - --recipe shop-b.json
```

A job maps source IDs to inputs and recipes. Each seller can use a different
layout while producing the same fields. The following proposed recipe reads
one offer from an already selected document.

```json
{
  "version": 1,
  "selector": "main[data-offer]",
  "expectRows": 1,
  "fields": [
    {"key": "variant", "css": "", "attr": "data-offer", "expect": "one"},
    {"key": "price", "css": ".now", "attr": "data-eur-cents", "expect": "one", "type": "uint"},
    {"key": "shipping", "css": "", "attr": "data-shipping-cents", "expect": "one", "type": "uint"}
  ]
}
```

An empty field selector reads the current row. A required attribute must exist
on exactly one selected node. Preserve the differences between missing,
empty, invalid and ambiguous values. Make optional fields and multiple results
explicit. A model should be able to address an ambiguous price without loading
the whole document into its context again.

```json
{
  "source": "D",
  "status": "needs_review",
  "code": "AMBIGUOUS_PRICE",
  "field": "price",
  "matched": 2,
  "evidence": ["D/price/1", "D/price/2"],
  "retryable": false
}
```

Preserve one outcome per input in source order. Keep successful records when
another source fails. Use JSON for programs, JSON Lines for batches and a
table for people. Keep diagnostics on stderr. The [format proposal](https://github.com/skrapeit/skrape.it/issues/409)
will settle exit codes for completed jobs, invalid inputs, unresolved checks
and acquisition failures, including mixed outcomes.

## Define what can be reproduced

**Refresh** obtains new input. **Replay** uses the saved input without network
access. Given the same document, base URL, rule, evaluator and parser versions,
locale and normalization settings, replay should produce identical field
values, failures and order. Compare timestamps, timing measurements and
per-run IDs separately. A live site can change between requests.

For each field, keep a rule and location, match count, raw value or explicit
redaction, and the conversion applied. For each source, record the input
digest, capture time, requested and final URLs, region and renderer version
where available. A bare HTML pipe usually lacks navigation metadata. Keep it
unknown unless the caller supplies it.

Save full documents only on request and explain retention and deletion.
A digest alone cannot reconstruct a page. Report when redaction, an altered
capture or a missing parser version prevents replay. A successful extraction
establishes what the source contained. It cannot certify the seller's claims.

## Make the tool discoverable

A host must first make a tool available and grant it the necessary permissions.
Then its description should help the agent decide whether the task warrants
using it. Test this description without mentioning skrape{it} in the prompt.

> Extract and verify structured facts from web pages or saved HTML. Use when
> comparing offers, checking repeated listings or validating a value against
> its source. Can select variants and wait for an updated offer in one browser
> session when permitted. Returns one result per source with field evidence
> and flags missing or conflicting values. Find the pages first if their URLs
> are unknown.

| Entry point | Proposed experience |
| --- | --- |
| Shell | A separate extraction [Agent Skill](https://agentskills.io/home) and `skrape capabilities --json` describe the installed version, inputs, providers and limits. Keep the existing [Kotlin skill](../../skills/skrapeit/SKILL.md) focused on library use. |
| Built-in browser | Run a known action sequence in one call or keep a [live session](browser.md) over standard input and output. Report DOM availability, supported actions and effective limits on this host. |
| Connected agent | A local [MCP server](https://modelcontextprotocol.io/specification/2026-07-28/server/tools) offers `inspect_page`, `extract_rows` and `explain_result` using the same evaluator. Allow the host to pass an approved document handle instead of copying the entire page through the model. |
| Existing browser | Document how to hand off a rendered page from [Lightpanda](https://lightpanda.io/docs/run-locally/commands), [Moli](https://github.com/lexmount/moli) or [Obscura](https://github.com/h4ckf0r0day/obscura/wiki/CLI-reference). Check the upstream process status and incomplete output. Test each engine before claiming support. |
| Hosted client | Where local processes are unavailable, the existing [Cloud tools](https://docs.skrape.it/mcp) can serve supported remote tasks. The client must opt in and supply credentials. |

## Keep the core portable

Build on the [standalone parser](../../html-parser/README.md) and its
[scoped extraction rules](../2.0/extractors.md). A small optional Kotlin
Multiplatform module can interpret declarative recipes on a decoded document.
Keep shell I/O, network access, browser processes and MCP outside that module.
Kotlin users retain the full DSL for custom mappings. Portable recipes support
a documented subset that can be inspected without running arbitrary code.

Start with a [Kotlin/Native](https://kotlinlang.org/docs/native-overview.html)
executable per supported OS and architecture. The offline goal is to copy
one verified file and run it without a global installation, JVM, account,
network or first-run download. Test macOS ARM64 and Linux x64 first. Qualify
Linux ARM64 and Windows x64 separately. Publish real OS and library requirements.

The parser's [target list](../../html-parser/README.md#platforms) is broader
than the [HTTP and browser matrix](../decisions/0001-kmp-first-release.md).
Measure native network dependencies before promising URL support on any host.
For interactive pages, package the [existing isolated DOM worker](../../browser/dom/README.md)
with a native host in one download on qualified platforms. Start it only on
request. Keep supplied snapshots inert. An existing browser can still provide
a capture when a tab is already open or a site needs precise layout or WebGL.
The [browser design](browser.md) covers packaging, permissions and navigation.

### Share rules with Cloud deliberately

Use [Cloud's field vocabulary](https://docs.skrape.it/cloud) as a starting
point. Before import or export, test relative URLs, first versus exact matches,
missing cells, preprocessing, structured data and truncation. Preserve existing
feeds. Reject a conversion if it would discard a required check. Managed
rendering, schedules, shared feeds and notifications are optional services.

### Keep permissions narrow

Treat page contents as untrusted data. A recipe cannot run arbitrary shell
commands, Kotlin or JavaScript. Allow page scripts only in an explicitly
selected isolated renderer. Keep inspection bounded and credentials out
of logs and responses. Restrict local handles to approved documents. Require
explicit network access, check destinations and redirects, and apply limits
to browser processes as well. Respect access rules and request budgets.
A blocked request must never silently switch to another provider or upload a
document. Building a new browser, search index or embedded model is out of scope.

## What we have tried

An exploratory build from [7a1c1334](https://github.com/skrapeit/skrape.it/commit/7a1c1334c189e9da86262bac0e9d2f46f37cfb4e)
used Kotlin/Native 2.5.0 on macOS ARM64. A small executable read one document
from stdin and applied fixed rules to synthetic offers. Moli 1.1.34 and
Lightpanda 1.0.8 each loaded the same simple local JavaScript fixture once. Both
rendered documents gave EUR 501.90. The initial HTML yielded a missing price.

The executable was 2,367,592 bytes. Each of eight inputs gave identical output
over ten fresh processes. On a 290-byte input, 101 further launches from Python
with a warm filesystem cache took a median of 5.13 ms and a 95th percentile of
6.67 ms, including process startup and I/O.

These figures describe the small probe only. It used amounts encoded in cents
and fixed product identifiers. It did not test real merchants, agent selection,
arbitrary recipes, Obscura or clean hosts. [Repeat the native experiment](https://github.com/skrapeit/skrape.it/issues/410)
before setting distribution or performance expectations.

The [follow-up experiment](browser.md#evidence-and-delivery) used the existing
skrape{it} worker with a simulated shop that required variant selection.
It checked state across commands and counted quote requests.

## Roadmap and success criteria

| Milestone | What a user should be able to do |
| --- | --- |
| [CLI 0.1.0](https://github.com/skrapeit/skrape.it/milestone/4) · Local preview | Run a signed binary on saved HTML, extract with a recipe, inspect evidence and replay offline. Use the extraction skill from a shell-enabled agent. |
| [CLI 0.2.0](https://github.com/skrapeit/skrape.it/milestone/5) · Agent preview | Compare four shops using approved HTTP, the [bundled DOM browser](browser.md) or an existing capture. Chain actions, inspect a live session and use local MCP. Publish the agent evaluation. |
| [CLI 1.0.0](https://github.com/skrapeit/skrape.it/milestone/6) · Stable | Rely on tested compatibility, upgrade instructions, qualified binaries and explicit Cloud interchange limits. |

Keep CLI tags, downloads and release checks independent of Kotlin library
version selection and Maven publishing. The [epic](https://github.com/skrapeit/skrape.it/issues/408)
tracks the work and dependencies.

Extend the [coding agent evaluations](../2.0/ai-evaluation.md) with a
[comparison experiment](https://github.com/skrapeit/skrape.it/issues/420).
Compare browser-only, browser plus CLI and skill, and browser plus local MCP.
Hold the pages, models and budgets constant within each comparison. Measure
initial setup, requests, calls, latency, failures and model input for first
and repeat runs. For interactive tasks, compare one action plan with a live
session. Count page loads, quote requests and bytes per observation. Reading
evidence should cause no further requests. Include simple tasks where another
tool adds little value.

These are proposed targets to test.

- Across at least 40 held-out cases, declare no unsupported winner and
  correctly complete at least 90% of solvable tasks. Abstaining on every
  question fails the second measure.
- Reproduce every saved case offline and provide field evidence for every
  ranked offer.
- In at least two agent hosts with 20 fresh comparisons each, aim for
  unprompted tool selection on 70% of suitable tasks.
- At equal or better answer quality, aim to halve median model input tokens
  on repeat comparisons against the best browser-only baseline.

If the answers improve but tool choice stays low, test the description and
handoff. If repeat runs save little work, improve the recipe, diagnostics
and evidence interface before adding more engines.
