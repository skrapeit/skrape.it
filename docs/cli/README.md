# skrape{it} CLI product vision

**Product direction · [Epic #408](https://github.com/skrapeit/skrape.it/issues/408) · Independent of the Kotlin 2.0.0 release**

[Delivery roadmap](roadmap.md) · [Agent workflow](agent-workflow.md) · [Browser sessions](browser.md) · [Distribution](distribution.md)

Turn a one-off web search into an extraction you can check, repeat and share.
A person or an agent should be able to ask where a value came from, inspect the
evidence and run the same rule tomorrow without asking a model to interpret
every page again.

The [development build](../../cli/README.md) runs locally on macOS ARM64
and glibc Linux x64. There is no public CLI release yet. Check
[what works from source](roadmap.md#what-works-from-source) before choosing
an engine. The [Kotlin library](../../README.md) and
[Cloud MCP tools](https://docs.skrape.it/mcp) have separate release tracks.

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

The [four shops and prices](../../cli/examples/four-shops/README.md) are fictional. Assume one unit, tax included and prices in EUR.
If the user provides only shop names, the agent uses its search or browser tools to
locate the pages. If the variant or delivery region would change the answer, it
asks for that detail. A browser can pass along a page it already has open.

| Source | What the page contains | What the comparison can say |
| --- | --- | --- |
| A | EUR 499.00, free delivery and a EUR 9.99 accessory outside the offer | EUR 499.00 delivered. The accessory belongs to a different item. |
| B | The rendered capture shows EUR 489.00 plus EUR 12.90 shipping. The raw page has only an accessory until JavaScript runs. | EUR 501.90 delivered. In the separate [interactive example](browser.md), select 256 GB and confirm the region before trusting the new quote. |
| C | EUR 399.00 for the 128 GB variant | Exclude it and explain the mismatch. |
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

With the [local build](../../cli/README.md#build-and-try-it), run these
commands from the repository root. Set `binary` to the executable path.
Both extractions return 49900 cents. The accessory sits outside `main`.

```sh
fixtures=cli/contracts/v1/examples
"$binary" extract - --css 'main .now' --attr data-eur-cents --type uint --one < "$fixtures/a.html"
"$binary" extract - --recipe "$fixtures/offer.json" < "$fixtures/a.html"
"$binary" inspect "$fixtures/d.html" --limit 5
```

A browser can [hand off an existing document](../../cli/handoff/README.md)
through stdin or a local file. Check the producer's exit status and the
capture's completeness before trusting a result.

A job maps source IDs to inputs and recipes. Each seller can use a different
layout while producing the same fields. This [v1 recipe](../../cli/contracts/v1/examples/offer.json)
reads one offer.

```json
{
  "recipeVersion": 1,
  "selector": "main[data-offer]",
  "expectRows": 1,
  "fields": [
    {"key": "variant", "css": "", "attr": "data-offer", "expect": "one"},
    {"key": "price", "css": ".now", "attr": "data-eur-cents", "expect": "one", "type": "uint"}
  ]
}
```

An empty field selector reads the current row. A required attribute must exist
on exactly one selected node. Preserve the differences between missing,
empty, invalid and ambiguous values. Make optional fields and multiple results
explicit. A model should be able to address an ambiguous price without loading
the whole document into its context again.

In the [sample result stream](../../cli/contracts/v1/examples/results.jsonl),
source D has status `needs_review` and a `FIELD_COUNT` diagnostic with two
matches. Use `D/1/price/1` and `D/1/price/2` to inspect the two observations.
The four-shop example uses a different rule. It requests every price, so
extraction succeeds with both candidates. In either case the comparison must
leave D unresolved. The [v1 contract](../../cli/contracts/README.md) defines ordering, exit codes and
how to interpret an incomplete stream.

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
| Shell | A separate extraction [Agent Skill](../../skills/skrape-cli/SKILL.md) and `skrape capabilities --json` describe the installed version, inputs, providers and limits. Keep the existing [Kotlin skill](../../skills/skrapeit/SKILL.md) focused on library use. |
| Built-in browser | Run a known action sequence in one call or keep a [live session](browser.md) over standard input and output. Report DOM availability, supported actions and effective limits on this host. |
| Connected agent | The local [MCP server](../../cli/mcp/README.md) exposes tools for approved documents or a job, depending on how the host launches it. Use the job ID to [run a reviewed job in one call](agent-workflow.md#one-call-on-the-second-visit). |
| Existing browser | Document how to hand off a rendered page from [Lightpanda](https://lightpanda.io/docs/run-locally/commands), [Moli](https://github.com/lexmount/moli) or [Obscura](https://github.com/h4ckf0r0day/obscura/wiki/CLI-reference). Check the upstream process status and incomplete output. Test each engine before claiming support. |
| Hosted client | Where local processes are unavailable, the existing [Cloud tools](https://docs.skrape.it/mcp) can serve supported remote tasks. The client must opt in and supply credentials. |

## Keep the core portable

Build on the [standalone parser](../../html-parser/README.md) and its
[scoped extraction rules](../2.0/extractors.md). The [Kotlin Multiplatform engine](../../cli/engine)
interprets declarative recipes on a decoded document.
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
The [native library plan](../decisions/0004-native-http-and-dom.md) extends
HTTP and domBrowser for ordinary Kotlin consumers. The experimental CLI builds reuse those
implementations. Verify the native transport and system dependencies on each host.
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

The [delivery roadmap](roadmap.md) records current capabilities, the sequence
of dependent work, release gates and decisions for each milestone. The
[epic](https://github.com/skrapeit/skrape.it/issues/408) tracks execution.

| Milestone | Main outcome |
| --- | --- |
| [CLI 0.1.0](https://github.com/skrapeit/skrape.it/milestone/4) | Validate, extract, explain, replay, test and diff on saved inputs. Ship signed downloads and a task skill. |
| [CLI 0.2.0](https://github.com/skrapeit/skrape.it/milestone/5) | Run a checked four-shop job via CLI or MCP. Use HTTP, the bundled DOM engine, live sessions and existing captures. |
| [CLI 0.3.0](https://github.com/skrapeit/skrape.it/milestone/7) | Test the installed product, a second domain, packaging channels and recovery. Publish the beta support matrix. |
| [CLI 1.0.0](https://github.com/skrapeit/skrape.it/milestone/6) | Freeze verified contracts. Rehearse upgrades, rollback and independent releases. |

Extend the [coding agent evaluations](../2.0/ai-evaluation.md) with
[matched first and repeat runs](roadmap.md#how-to-measure-agent-value).
Require no unsupported winner, at least 90% correct completion of solvable
tasks on recommended integrations and reproducible offline results. Measure
unprompted selection and repeat input tokens separately. Publish failures
alongside successes. The [distribution plan](distribution.md) explains how
an agent or human gets the tested version on a particular host.
