# Portable extraction contracts · v1

Preview contract for [#409](https://github.com/skrapeit/skrape.it/issues/409).
The [job](v1/examples/job.json) reads three saved pages with one
[offer recipe](v1/examples/offer.json). The [expected JSON Lines](v1/examples/results.jsonl)
are the reference output for future Kotlin, shell and agent consumers.

| Source | Observation | Result |
| --- | --- | --- |
| [A](v1/examples/a.html) | The first price is for an accessory outside the row. | `price` is 49900 EUR cents. |
| [D](v1/examples/d.html) | Two prices in the offer, 46900 and 51900. | Omit `price`. Report `FIELD_COUNT` with both references. |
| [M](v1/examples/missing.html) | One matching element lacks the amount attribute. | Omit `price`. Report `MISSING_ATTRIBUTE` with one matched node. |

The run has complete coverage and two unresolved sources. It exits 3. No seller
ranking follows from these records. All examples are original synthetic fixtures
under the [repository license](../../LICENSE). Version strings in the
[example manifest](v1/examples/saved-run.json) are illustrative.

The [Studio data attribute example](studio/README.md) shows a reversible,
offline subset with explicit limits. It creates no feed or network grant.

## Reading the contracts

Use UTF-8 JSON with unique member names. Load the [Draft 2020-12 schemas](v1/)
by their `$id` from local files, including [common definitions](v1/common.schema.json).
The IDs are identifiers only. Never fetch a schema selected by input.
Each document names its own schema version. Reject unsupported versions and
unknown properties. CLI releases, Kotlin library releases and each schema
evolve independently. A higher CLI version never silently upgrades a saved rule.

| Boundary | Contents | Authority |
| --- | --- | --- |
| [Job](v1/job.schema.json) | Ordered source IDs each name a recipe and either a file or a caller-bound input. A bound input can have a plan. | Caller resolves every reference using approved roots or handles. |
| [Recipe](v1/recipe.schema.json) | Row selector and ordered field rules on one decoded document. | Data only. No transport, commands, scripts, templates or callbacks. |
| [Action plan](v1/plan.schema.json) | Ordered click, fill, Enter, wait and assert steps in one live session. | Caller explicitly grants the browser, destinations and parameters. |
| [Saved run](v1/saved-run.schema.json) | Manifest binding exact observations, rules, versions and settings. | Caller controls storage, retention, access and deletion. |

Jobs accept 1–64 sources, recipes 1–32 fields and plans 1–32 steps.
Selectors have a 1,024 code point limit and scalar strings a 4,096 code
point limit. A host may impose smaller budgets.

Use stable case-sensitive IDs, starting with an ASCII letter followed by up to
63 ASCII letters, digits, dots, underscores or hyphens. Keep a source ID across
refreshes when it denotes the same logical source. A file name is a single
permitted name. Reject path escapes, symlink escapes, expired handles and
cross-client access even for valid IDs. An opaque handle conveys no authority.
Files and piped HTML are inert. Never implicitly request network access, run a
plan on a capture or change providers.

In the [plan example](v1/examples/plan.json), the caller binds `deliveryPostcode`
as a string to a fill step, preserving leading zeros. Never interpolate a
parameter into selectors, paths, URLs or code. Keep secrets and grants outside
all documents, results, errors and logs. A click or fill requires exactly one
target. Wait for a matching element within the caller's deadline. Stop on
failure and report the one-based step. The preceding `step - 1` steps are
confirmed. Report `ACTION_TARGET_COUNT` with the actual count when a click
or fill cannot be dispatched, `WAIT_TIMEOUT` when the required element never
appears and `ACTION_UNCERTAIN` when dispatch may already have occurred.
Mark coverage partial and keep only confirmed evidence. Never automatically
retry any of these failures.

### Preflight

Validate the whole job and all referenced definitions before acquiring any
page or running any action. Reject malformed input (`INVALID_INPUT`),
unsupported schema versions (`UNSUPPORTED_VERSION`) and unknown actions or
conversions (`UNSUPPORTED_OPERATION`). Check unique source IDs and field keys
(`DUPLICATE_ID`), compile every selector (`INVALID_CSS`), then check parameters,
capabilities, grants and budgets. Schema validation alone cannot verify CSS,
uniqueness by key, permissions or cross-record references.

Return the first [diagnostic](v1/diagnostic.schema.json) in input order,
with a JSON Pointer relative to the offending definition (empty for its root).
The [invalid plan](v1/invalid/plan.json) produces this
[preflight diagnostic](v1/examples/diagnostic.json). Emit no source records.

Preflight errors may include a short `hint` with a recovery step. Display
it as text. Branch on the stable `code` and `pointer`. For example, an
existing save destination still returns `DENIED` and suggests a fresh
directory. A hint never grants access or includes a path, URL or page value.
Update the pre-release v1 schema together with the executable. Older strict
validators reject the new field.

## Evaluating one recipe

Start with the [Kotlin extractor semantics](../../docs/2.0/extractors.md)
and [Cloud field names](https://docs.skrape.it/cloud). This subset requires
explicit cardinality and URL conversion. Do not silently import a Cloud rule
with different semantics.

1. Apply `selector` to the document using the pinned HTML parser's CSS syntax.
   Visit rows once in document order. `expectRows` is an exact count or
   `"many"` for zero or more. A mismatch emits `ROW_COUNT` with the actual
   count and no rows.
2. Within each row, visit `fields` in recipe order. Empty `css` selects that
   row itself. Other selectors apply only to its descendants, including every
   arm of a comma list. Count distinct matched nodes in document order before
   reading attributes or converting values.
3. Apply the field's `expect`. A cardinality error emits `FIELD_COUNT`.
   Every field failure omits the key and retains the other fields. Never
   choose a convenient candidate or drop a failing element from a list.

| `expect` | Zero nodes | One node | Several nodes |
| --- | --- | --- | --- |
| `one` | Error | Scalar | Error |
| `optional` | `null` | Scalar | Error |
| `many` | `[]` | Singleton list | List in document order |

Missing or empty `attr` reads normalized parser `text`. A named HTML
attribute uses its lowercase name. Missing on any selected node yields
`MISSING_ATTRIBUTE`, even for `optional`. Present empty attributes and empty
text yield `""`. Apply `type` independently to each value.

- `string` (default) preserves that value, including relative URLs.
- `uint` accepts only one or more ASCII digits in the range 0 through
  9007199254740991, returning a JSON integer. Leading zeros are allowed.
  Empty, signed, decimal, localized or overflowing values yield `INVALID_VALUE`.
  The caller defines units. There is no implicit price or currency parsing.
- `url` requires `href` or `src`. Resolve a nonempty reference against
  the supplied effective base URL using the pinned parser's URL resolver.
  Absolute HTTP(S) links work without a base. A missing required base,
  invalid URL, user info or unsupported scheme yields `UNRESOLVED_URL`.
  Resolution performs no request.

## Source records, evidence and output

A [source record](v1/result.schema.json) carries a run ID, source ID, ordered
rows, structured run diagnostics and [evidence](v1/evidence.schema.json).
The [HTTP preview](../http/README.md) also supplies the optional `capture`
object. Its SHA-256 covers the UTF-8 bytes of the decoded document. A failed
acquisition has a reason and a null digest. Ordinary local records omit
`capture`. A [host-supplied snapshot](../handoff/README.md) instead uses
`capture.kind = "supplied"` with explicit nulls for unavailable metadata.
These claims come from the host, independently of HTTP acquisition.
The original preview schema rejects the new property. Update strict validators
before enabling URL acquisition. A capture description alone cannot replay a page.

Within a run, the reference `D/1/price/2` means source D, first row, field
`price`, second matched node. Ordinals are one-based, scoped to this input
and rule. Use explicit domain keys for comparisons across documents.
`rule` is a zero-based JSON Pointer into the source recipe. Keep a location,
exact node count and conversion for each referenced value. For required misses
use the diagnostic's source, row, field and count. Never fabricate a raw value.

Return at most 16 references per source page in row, field and candidate
order. Limit each raw value to 128 Unicode code points. Redact sensitive,
unapproved or longer values with `redacted: true` and omit `raw`. If more
references exist, set `evidenceTruncated`. For saved runs supply a bounded,
caller-scoped continuation handle that expires with the archive. Stateless
commands (including a replacement recipe) return `continuationUnavailable`
with `RUN_NOT_SAVED` in its place. They keep no hidden input cache. Shortening evidence alone changes neither
coverage nor status. Never clip a scalar to make it look complete.

The host enforces finite limits before and during processing. If a limit cuts
short acquisition or evaluation, keep completed observations, report
`LIMIT_REACHED` and partial coverage. Use `INCOMPLETE_INPUT` for a known
incomplete capture. Never report a lower bound as an exact count.
Reserve space for failures and the summary before emitting output. Reject
an impossible budget at preflight.

- `ok` means complete processing and all required checks resolved.
- `needs_review` preserves observations with unresolved checks or partial
  processing. Ambiguity by itself has complete coverage.
- `failed` means no trustworthy observation for that source. Return partial
  coverage and the cause. Continue with the remaining sources.

Reserve stdout for the selected format. Emit a single [JSON object](v1/response.schema.json)
or one compact JSON object per LF-terminated line for JSON Lines. In both
cases include exactly one result per input in job order even if providers
finish out of order. End with one [summary](v1/summary.schema.json) for the
same run. Count `needs_review` sources as unresolved and `failed` separately.
Coverage is partial if any source is partial. Keep human diagnostics on
stderr. In machine mode preflight writes one diagnostic on stderr and
leaves stdout empty. No logs, prompts, colors or page dumps in output.

| Exit | Decision |
| --- | --- |
| 0 | All sources resolved with complete coverage. |
| 2 | Preflight failed. No work started. |
| 3 | At least one observable result and any unresolved or failed source. |
| 4 | All sources failed or no trustworthy run could be emitted. |
| 130 | Interrupted by the caller with SIGINT. |

A broken pipe, missing final record, invalid framing, mismatched IDs, counts,
order or exit code invalidates the run. Early lines remain provisional. Never
claim success, infer a removal or issue alerts from an incomplete stream.

## Offline replay

Validate the manifest and verify the original job, recipes, result stream and
exact UTF-8 HTML bytes against its SHA-256 digests before replay. Hash files as saved, including line endings.
Persist the effective base (null when absent), encoding, normalization,
locale, limits, CLI, library, parser, evaluator and schema versions. Include
a plan digest and version if used. Record capture time, region, requested
and final URLs and renderer version when safely known. Use null for unknowns.
Do not store secrets in URLs. A manifest retains no HTML by itself. Use
`reference` for caller-approved originals and `snapshot` only with explicit
permission to retain bytes. The local preview also records failed acquisitions
as `missing` with a null input digest. HTTP sources can include the same
bounded `capture` object as the result record. Strict readers must support
these additions before handling failed and HTTP acquisitions.

Replay only the final captured documents offline. Never repeat navigation,
plans or external actions. Reject missing, changed, redacted or incompatible
inputs with `INPUT_MISSING`, `INPUT_CHANGED`, `INPUT_REDACTED` or
`INCOMPATIBLE_REPLAY`. A run without every required capture is unavailable
for exact replay. Compare ordered sources, rows, typed values, diagnostic
codes and locations, evidence references, coverage and exit status under
the same rules and limits. Exclude run IDs, handles, timestamps, elapsed
times and JSON object member order. Changed rules start a separate evaluation.

## Check the examples

From the repository root, install the validator in a test-only environment.
The tests resolve schema references offline and check the positive and
[negative fixtures](v1/invalid/), stream invariants and saved file digests.
The [shared engine tests](../README.md#evaluate-a-saved-page) use these
same examples to check extraction on JVM and both native hosts.

```sh
python3 -m venv cli/contracts/build/venv
cli/contracts/build/venv/bin/python -m pip install --only-binary=:all: -r cli/contracts/requirements.txt
cli/contracts/build/venv/bin/python cli/contracts/test_contracts.py -v
```
