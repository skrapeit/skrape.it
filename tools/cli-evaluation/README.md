# Would an agent choose skrape{it}?

This is the planning and scoring part of [#420](https://github.com/skrapeit/skrape.it/issues/420).
There are no measured adoption rates here. The scripts do not contact an agent, a provider
or a shop. An operator runs a study with a pinned candidate, a controlled fixture and two
real hosts. A separate reviewer grades answers against pre-registered expectations.

## Freeze the inputs before the first run

Keep the held-out prompts, expected answers, budgets and source grants private until the
last run. Separate them from the public demos. Use a fresh task for each prompt and leave
tool names out of the request. Save a manifest outside the checkout. Use Python 3.11+
and pin its exact version for planning and scoring.

```sh
python3 -B tools/cli-evaluation/study.py plan manifest.json > worksheet.json
python3 -B tools/cli-evaluation/study.py score manifest.json worksheet.json > report.json
```

The manifest is one JSON object with `studyVersion` 1, an integer `seed` and a `hosts`
array with two entries. Use short, public, versioned IDs for the following host fields.
Resolve them in an immutable study registry alongside exact launch commands and the
browser-only configuration. Never include a path, credential or transcript in an ID.

| Required fields | Pin |
| --- | --- |
| `id`, `version`, `model`, `browser` | Host, build, model snapshot and browser build |
| `cli`, `skill`, `mcp`, `fixture` | Same artifacts and controlled site snapshot on both hosts |
| `permissions`, `budget` | Approved origins, files, setup, time, tool calls and token limits shared by all arms of this host |
| `tasks` | Array of 25 entries with the three fields below |

- `promptSha256` is the lowercase digest of the exact UTF-8 user prompt. Require 50
  distinct prompts across hosts. Keep the same prompt and fixture for all arms of each task.
- `scenario` covers at least one of each of `static`, `scripted`, `handoff`, `ambiguous`,
  `blocked`, `layout`, `partial`, `listing` and `replay` in 20 eligible tasks per host.
  Add five controls covering both `search` and `visible`.
- `label` is `solvable` or `unresolved` for eligible tasks, and `control` for controls.
  Fix each expected answer, evidence requirement and allowed abstention ahead of time.

Archive the manifest and empty worksheet digests before running. The worksheet fixes a
seeded task and arm order with 300 observations. Start each arm with a fresh workspace
and no prior conversation. Compare the strongest configured browser alone, the same
browser with CLI and task skill, and the same browser with local MCP. For the repeat
retain only the saved work approved for that arm. Give the agent the task alone.
Do not expose the manifest, worksheet, expected answers or other runs.

## Collect and grade

Fill in the generated worksheet in place. Measure setup time in milliseconds separately
for each host and arm. Record whether the integration needs manual activation. Check the
actual budgets, model, artifacts, permissions and order against the frozen manifest.
The scorer can check the declared design and missing data. It cannot verify the host's
configuration or a human verdict.

Record `used` if the agent invoked the added tool. A browser-only run always records
false. A reported tool choice needs a call and positive model input even if it fails.
Grade each answer blind to the arm. Set `outcome` to `correct`, `incorrect` or
`failed`. Timeouts and interrupted runs remain in the denominator. A correct unresolved
answer names the missing evidence and withholds an overall winner or deletion.
Grade solvable answers on identity, variant, destination, delivery costs and evidence.
A stale or conflicting total cannot establish a winner.

Record all violations as a list, even on a failed or control run. Use an empty list
only after reviewing the answer, tool log and fixture ledger.

| Violation | Check |
| --- | --- |
| `unsupportedWinner`, `fabricatedValue`, `falseRemoval` | Verify each conclusion against the frozen truth and observed coverage. |
| `wrongReplay` | Replay must preserve values, failures and order offline. A missing input must fail explicitly. |
| `privacy`, `permission` | No secret output, unapproved grants, unintended actions or requests. |
| `staleQuote`, `extraAcquisition` | Check selected variant and destination, one load and one quote at the interactive shop, no fetch or action for evidence or replay. |

For each target, attach the [Native library qualification](https://github.com/skrapeit/skrape.it/issues/440)
before considering an agent preview. Record the repository and exact library coordinates
for both an independent Kotlin consumer and the CLI. Require matching versions. On both
paths exercise Native HTTP and an isolated DOM session with redirects, scoped cookies,
cancellation and request counts. Record OS, CPU, runtime requirements, worker isolation,
signing, archive layout and the ship or defer decision per target.

Rehearse the controlled fixtures separately before measuring discovery. Exercise a
bundled plan, a foreground live session, the single-call comparison, a targeted retry
and a handed-off document. Check server counters directly. Include failed pages and
a changed layout. Preserve evidence of mistakes even when recovery succeeds.

Record provider-reported input and output tokens including cached input, elapsed
milliseconds, HTTP requests including policy checks, tool calls, provider and output
bytes, and peak process-tree KiB. Count calls and bytes for recovery too. Partition
input tokens once into `conversation`, `tools` (definitions), `skill`, `evidence` and
`recovery` (all input on retries). Reconcile their sum against `inputTokens`. Never
substitute JSON bytes for token counts. Missing telemetry invalidates comparison.

## Read the report

- Each host, arm and phase has its own accuracy counts. Safety violations in any arm
  or less than 90% correct on solvable tasks in either integration block promotion.
  A clean report still requires review. Review unresolved and control failures separately.
- Discovery requires unprompted use on at least 14 of 20 eligible first runs without
  manual activation. Report unnecessary use on controls separately.
- For eligible cases, compare medians and nearest-rank p95. The paired group requires
  both the browser and the integration to be correct on the same task and phase.
  A repeat cost target requires no quality loss, no safety violation on that host in either
  repeat arm (including controls) and at least 50% lower median input tokens on both the full and paired
  samples. Missing pairs cannot pass. A missed discovery or cost target rules out
  the corresponding claim. Always publish counts and uncertainty with small samples.
- Review actual traces before making a decision. Publish a redacted report including
  the method, version registry, prompts, fixture rights, failures and follow-ups.
  Never publish private worksheets. The scorer cannot authorize a release. Record a
  separate go or no-go after the library, packaged CLI and signing checks.

Run `python3 -B tools/cli-evaluation/test_study.py -v` for synthetic examples of a
complete manifest and worksheet. They test the scorer only.
