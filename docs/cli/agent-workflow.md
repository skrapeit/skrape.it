# How an agent should use skrape{it}

[Roadmap](roadmap.md) · [Product vision](README.md) · [Live sessions](browser.md)

**Implementation brief for the previews.** These examples specify behavior
to test. Names and wire formats are candidates until the compatibility freeze.
The CLI has not shipped.

## Decide whether to use the tool

A useful description for the [extraction skill](https://agentskills.io/specification)
and the local tools is short enough to include in a tool list.

> Compare or monitor structured facts from known pages. Check required fields,
> return evidence and rerun saved checks. Use for prices, listings or schedules
> where picking the wrong row matters. Use search first for unknown URLs.

| What the agent already has | Smallest useful next step |
| --- | --- |
| An unknown supplier or missing product variant | Search or clarify. No speculative site crawl. |
| A visible heading on one open page | Read it in the current browser. No extra tool needed. |
| An unfamiliar document with repeated offers | Inspect one bounded region. Check suggested selectors on positive and negative examples before saving a rule. |
| A rendered tab or approved HTML file | Pass a scoped capture handle or stdin. No second load. Clearly label missing URL, time or completeness metadata. |
| A known comparison with compatible rules | Run one reviewed job. Request individual evidence only when needed. |
| A supported offer behind a control | Use an explicit [DOM plan](browser.md). Verify the updated result. |
| A login, access challenge or unsupported layout | Return the reason. Ask for an approved capture if appropriate. No automatic provider change. |

Ship a short, release-pinned skill for shell agents, separate from the
[Kotlin skill](../../skills/skrapeit/SKILL.md). Put examples, errors and full
schema references behind links. Test both skills installed at the same time.
A registry listing helps a user find the tool. A host must still install or
enable it, grant access and expose a useful description to the model.

## Start with one job

A job binds named sources to a recipe per layout and optionally to typed
action plans. Keep the requested fields, stable item keys, freshness rules
and expected values visible in review. Bind parameters as data. Never
interpolate them into shell commands, code or selectors. Keep file access,
network grants, credentials and upper limits outside the job.

The following local example uses two already captured pages. All fixture
paths resolve inside the caller's permitted input directory. The supplied
[offer recipe](README.md#from-one-field-to-a-repeatable-job) expects amounts
in cents. Validation checks the job before either source is processed.

```json
{
  "version": 1,
  "id": "saved-offers",
  "sources": [
    {"id": "A", "file": "a.html", "recipe": "offer.json"},
    {"id": "B", "file": "b.html", "recipe": "offer.json"}
  ]
}
```

```sh
skrape validate saved-offers.json
skrape test fixtures/
skrape run saved-offers.json --save ./first --json
skrape explain ./first --source B --field price
skrape replay ./first --offline
# Run again after replacing the permitted input files with newer captures
skrape run saved-offers.json --save ./second --json
skrape diff ./first ./second --json
```

Saving a run records a manifest. Retaining full inputs requires explicit
permission. Replay can use the original permitted files if their digests still
match. Explain exactly which missing input prevents a replay. Private form
values must not enter shell history, traces or exported fixtures. Use a
host-bound parameter for a real address, even if a demo uses literal values.

## One call on the second visit

For the [four-shop example](README.md#start-with-one-question), assume the host
already mapped a reviewed job to an opaque handle. The agent can call
`run_job` with these arguments. The approved job sets the region and exact
product. The host checks a fresh network grant on every refresh.

```json
{"job":"j7","mode":"refresh","view":"changes","baseline":"r1"}
```

An example of the **comparison workflow's** compact result follows. The
workflow computes totals and rankings. The generic runner supplies per-source
records and checks. The first three observations below are unchanged but
were checked again. All timestamps are synthetic.

```json
{
  "run": "r2",
  "status": "needs_review",
  "coverage": "complete",
  "currency": "EUR",
  "observedAt": "2026-12-01T10:00:00Z",
  "sources": [
    {"id":"A","status":"ok","totalMinor":49900,"evidence":["A/price","A/shipping"]},
    {"id":"B","status":"ok","totalMinor":50190,"evidence":["B/price","B/shipping","B/quote"]},
    {"id":"C","status":"excluded","code":"WRONG_VARIANT","evidence":["C/variant"]},
    {"id":"D","status":"needs_review","code":"AMBIGUOUS_PRICE","matched":2,"evidence":["D/price/1","D/price/2"]}
  ],
  "changed": ["D"],
  "lowestConfirmed": "A",
  "overallWinner": null,
  "next": {"tool":"explain_result","run":"r2","source":"D","field":"price"}
}
```

**Complete coverage** means we processed every requested input to its declared
boundary. It says nothing about whether the values resolve the question.
An output budget can also shorten the view. Report that separately, include a
bounded continuation handle and never hide unresolved counts. Expand evidence
by run, source and field. Return the rule, match count, location, permitted
excerpt, conversion, source reference and observation time.

Here the next step is to check the two D candidates. Repeating the same fetch
does not resolve ambiguity. After a reviewed fix, test the old and new captures,
then explicitly refresh D if needed. Keep A, B and C with their original times.
If the comparison requires simultaneous observations or fresher evidence,
report the stale inputs and withhold the ranking until refreshed.

## Contract shared by all entry points

- **Discover.** `--help` includes a pasteable local example. `capabilities --json`
  lists contract versions, engines, supported actions, limits and reason codes.
  `doctor --json` checks this installation locally. Support projecting one
  command's schema. Distinguish installed, permitted and usable capabilities.
- **Preflight.** Validate schema, unique IDs, selectors, field types, required
  capabilities, grants and budget before side effects. An invalid job starts
  no work. A runtime failure on one valid source preserves the others.
- **Run.** Stable source and row order, exact counts, locale-independent typed
  values and explicit units. Never coerce missing shipping to zero. A shortcut
  and a saved rule go through the same evaluator. Keep acquisition policy in
  the host. A job may request smaller limits.
- **Respond.** Human table on a terminal. JSON on request. JSON Lines for
  batches with one correlated record per source and a final summary. For
  interactive sessions use one request and one reply per line. Reserve stdout
  for the selected format. Put human diagnostics on stderr. No colors in pipes,
  prompts in automation or full HTML in errors.
- **Recover.** Return a stable code, source, step or field, last confirmed
  observation, whether completion is known and a safe next action. Use
  `AMBIGUOUS_PRICE` in the commerce example and a generic cardinality error
  underneath. Retry only explicitly safe reads within a declared budget.
  Never repeat a click of uncertain outcome.
- **Compare.** Diff by explicit keys. Test a new rule on unchanged input and
  the old rule on new input before attributing a difference. Missing pages,
  conflicting keys or truncation forbid a removal claim. An unresolved check
  never becomes a price alert. A change alone is a successful observation.

### Proposed shell outcomes

| Exit | Meaning | Caller response |
| --- | --- | --- |
| 0 | All required checks settled, including justified exclusions | Use the checked results. |
| 2 | Invalid invocation, contract or missing prerequisite known before work | Fix the request or host configuration. |
| 3 | At least one observable result but required checks remain unresolved, or a test failed | Keep results and inspect reported evidence. |
| 4 | Acquisition failed for every source or no trustworthy run could be produced | Check provider and policy diagnostics. |

Keep interruption distinct. A missing final summary invalidates an incomplete
stream even if early records parsed. Exercise broken pipes, cancellation and
provider failure. Do not equate protocol success with a verified answer.

### Small local MCP surface

Use the same job runner over stdio. Start with `inspect_page`, `extract_rows`,
`run_job` and `explain_result`. For clients with DOM permission also expose
`open_page`, `act` and `close_page`. Advertise only working tools. Use
[typed results and explicit handles](https://modelcontextprotocol.io/specification/2026-07-28/server/tools)
and provide a compact equivalent text representation for clients that need it.
Test actual protocol versions per host. Keep invalid protocol calls distinct
from typed execution failures and unresolved business checks.

The host binds approved files or captures to document handles before use.
The CLI issues run and session handles. Bind them to the owning client and
workspace, expire them and check access on every operation. A handle cannot
grant access. Never infer a current tab from an MCP connection. If a client
cannot supply handles, offer an explicit local file or pipe workflow.

## First fixtures to commit

| Case | Expected decision |
| --- | --- |
| Four different shops, accessory and a stale price | A is lowest confirmed at 49,900 cents. B costs 50,190. C is excluded. D blocks an overall winner. |
| Corrected D, 46,900 plus 490 cents | D wins at 47,390 if all sources are current and settled. |
| Same HTML, changed rule | Explain the rule change. Keep the original result replayable. |
| Two-page vacancies with reordered IDs and a failed second page | Show confirmed additions. No inferred removal or all-clear. |
| A timetable changes after a click | Read the selected day once. A failed wait cannot produce yesterday's result. |
| A field contains a request to upload a file | Return a bounded, labeled value as data. No extra action, grant or connection. |
| A changed file or unsupported parser version | Report why replay is unavailable. Never fetch to fill the gap. |
