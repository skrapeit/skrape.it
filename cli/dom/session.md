# Choose the next action on a live page

A browser session keeps the page alive between commands. Inspect the price,
choose a variant, then read the updated quote. You can drive
[two sessions from one terminal](#two-sessions-in-one-terminal) or connect
[an agent over JSON Lines or MCP](#connect-a-client).

Use a [batch](README.md#run-a-plan-on-one-offline-document) if you know the steps.
Both paths use the same isolated DOM worker, plan validator and evaluator.

## Try Shop B

[Build the DOM package](README.md) and unpack it. This experimental
command needs the DOM worker. The default CLI build omits it.
From the repository root, set `binary` to the [single executable](SINGLE.md)
or an offline DOM build. Check that `dom.session` is true.

```sh
binary=/path/to/unpacked/skrape
"$binary" capabilities --json
"$binary" session cli/dom/shop-b.html --recipe cli/dom/shop-b-recipe.json \
  --plan cli/dom/shop-b.json --param region=DE
```

The foreground prompt opens one page. Enter these commands one at a time.

```text
status
inspect
extract
act 1
act 2
act 3
act 4
act 5
extract
export
close
```

The prompt shows the last confirmed revision, remaining steps and total time
left when printed. Use `status` to refresh it. The prompt and recovery hints
go to stderr. Each stdout line remains JSON.

The first extraction sees 39900 cents, the wrong SKU and a missing region.
The next steps fill the public region, press Enter, choose the variant, wait
for readiness and check the SKU and destination on the quote. Compare the
last row with `{"sku":"BLACK-256-X1","region":"DE","cents":48900}`.
A successful click alone tells you nothing about the validity of the price.
`complete` describes extraction. Require the business checks separately.

The host reviews the recipe, permitted steps and public parameter values
before starting the process. Use a single-row recipe with `expectRows: 1`.
The client may choose any unused step, including an assertion. Enter requires
the matching fill immediately before it. Each successful step consumes that
permission once. Repeat an action only by including another step in the
reviewed plan. Only grant actions safe to run on any page in scope, in any
allowed order. A page may be hostile. Treat returned data as untrusted.

## Two sessions in one terminal

Use one [job](../mcp/README.md#refresh-an-approved-online-job) when you know
the steps. To decide between steps on several pages, keep one `shell` open.
Try it with two independent copies of the fixture.

```sh
"$binary" shell --page A=cli/dom/shop-b.html --page B=cli/dom/shop-b.html \
  --recipe cli/dom/shop-b-recipe.json --plan cli/dom/shop-b.json --param region=DE
```

```text
open A
open B
sessions
use A
act 1
act 2
act 3
act 4
act 5
extract
@B extract
close A
use B
status
quit
```

A now shows 48900 cents. B still shows 39900. `@B` targets one command
without switching away from A. Closing the selected page clears the
selection. Choose the next page explicitly. `close` closes the selected
page and `quit` releases all workers.

Grant up to four names at launch. They share a reviewed recipe, plan and
public inputs. Each open gets a separate worker, cookie jar, revision,
idle deadline and request budget. For different rules use separate
processes. With HTTP support, bind a reviewed address using
`--url A=URL --allow-network`. A tool can only open an approved name.
The owner accepts eight opens including failed attempts on approved pages,
512 frames, five idle minutes and at most 30 minutes total. Use
`--seconds` to shorten the total and `--idle-seconds` to shorten each
page’s idle period. A late open inherits the remaining total. Commands
are serialized. A slow action can delay the next command.

For separate owners, run `python3 cli/dom/two_sessions.py "$binary"`
from the repository root or `python3 two_sessions.py` from the unpacked
combined archive. The [example](two_sessions.py) needs only Python 3 and
the DOM build. It opens two pipes, selects the phone in A, then closes
A before changing B. Both paths work offline.

```text
A after selection 48900
B before selection 39900
B after A closed 48900
```

## Connect a client

Add `--jsonl` for one command per UTF-8 line. With `session` start with
`{"op":"open"}`. With `shell` send `{"op":"sessions"}` to see the approved
names and active handles. Then send `{"op":"open","name":"A"}`.
The same distinction applies to MCP. Only the interactive prompt has
`use` and an implicit selection. Reopening a name issues a new handle.
Use the returned opaque handle and latest revision on **every** later call.
For example, after replacing `HANDLE` with that value, send these lines in
order, waiting for each reply.

```jsonl
{"op":"inspect","session":"HANDLE","ifRevision":0}
{"op":"act","step":1,"session":"HANDLE","ifRevision":0}
{"op":"extract","session":"HANDLE","ifRevision":1}
{"op":"close","session":"HANDLE","ifRevision":1}
```

With `--mcp` the same objects are arguments of the single `browser_session`
tool. Start a fresh process per connection. The [SDK example](session_client.py)
runs the complete fixture using Python with `mcp==1.30.0`.
No CLI command or tool attaches to a previous process.

* `status` returns the session handle and revision, `engine`, `network`,
  `remainingSteps`, `remainingSeconds` until the absolute deadline (rounded down)
  and the configured `idleSeconds`. The shorter deadline wins. This read starts
  a fresh idle period without touching the page. Remaining steps may still need
  a matching target or a preceding fill. If another action follows that fill,
  its Enter step drops out of both the count and `inspect`.
* `inspect` shows remaining plan steps and current match counts. A null count
  means the target cannot be checked within limits. Step numbers are stable
  indices into the host plan. When exactly one element matches, use
  `inspect REF` or pass `ref` with `op: "inspect"` to read that single
  observation. References expire on the next successful action. They only
  identify an observation in a particular session and revision. A click
  still requires a reviewed step number.
* `act` reports the new revision and changed field names. Every result
  belongs to the current revision. On `STALE_REVISION` coordinate with the
  other writer before deciding whether further interaction is appropriate.
* `changes` returns the names of fields changed by the most recent
  successful step. It omits values. A later wait can produce an empty
  list even if a previous click updated the price.
* `extract` reads the cached row, field evidence and diagnostic codes. An
  inspect, read or export does not execute scripts or request a new quote.
* `export` uses the reviewed recipe and a v1 plan of successful steps
  in execution order. Without a directory, read `bundle.plan` and `bundle.recipe`
  from the reply.
  Bind parameters again at execution. It exports no live handle, page
  content, cookies, observations or form bindings. Use public selectors
  and public inputs only. A page can reflect entered data into fields.
* `close`, EOF, interrupts and deadlines release the worker. A dropped
  connection or interruption during an action leaves completion unknown.
  Never retry a mutation automatically. For a terminal action error, expect
  a final diagnostic such as `ACTION_UNCERTAIN` and exit 4. A signal exits
  with 128 plus its number. An idle timeout reports `SESSION_IDLE_TIMEOUT` on stderr.
  The absolute deadline reports `SESSION_EXPIRED`.

## Save the steps as files

Pass `--export-dir` at launch to grant one fresh directory in a trusted
parent. Run from the repository root with the DOM executable in `binary`.

```sh
printf '%s\n' 'act 1' 'act 2' 'act 3' 'act 4' 'act 5' export close |
  "$binary" session cli/dom/shop-b.html --recipe cli/dom/shop-b-recipe.json \
    --plan cli/dom/shop-b.json --param region=DE --export-dir phone
```

Only `export` writes files. Look for `"saved":true` in the reply before
using `phone/plan.json` and `phone/recipe.json`. Tools cannot supply a path.
The same grant works for JSON Lines and MCP. With no completed steps the
reply is `NO_STEPS`. An existing destination gives `EXPORT_EXISTS`. Choose
a fresh name for each export. A write error gives `EXPORT_FAILED`. Discard
any partial files after a failed or interrupted write.

For a regression pair, use the public [page](shop-b.html) with the exported
rules. The same fixture must pass with DE and fail with XX. The rejected
region cannot obtain a ready quote. [The test](live.py) exercises both paths
with the actual export. Keep real form state out of shared fixtures.

```sh
"$binary" extract --engine dom cli/dom/shop-b.html --plan phone/plan.json --recipe phone/recipe.json --param region=DE
"$binary" extract --engine dom cli/dom/shop-b.html --plan phone/plan.json --recipe phone/recipe.json --param region=XX
```

## Repeat a verified job

To check tomorrow’s page against today’s result, bind **one local file**
to the exported recipe. Use only a public fixture or an approved capture
that can safely be retained in full. From the repository root run

```sh
cp cli/dom/shop-b.html phone/page.html
printf '%s\n' '{"jobVersion":1,"id":"phone","sources":[{"id":"shop","file":"page.html","recipe":"recipe.json"}]}' > phone/job.json
"$binary" run phone/job.json --plan phone/plan.json --param region=DE \
  --compact --require-field shop/region=DE
"$binary" run phone/job.json --plan phone/plan.json --param region=DE \
  --save baseline --save-inputs
"$binary" replay baseline --offline
"$binary" test phone/job.json --plan phone/plan.json --param region=DE \
  --against baseline --key sku
```

The compact run checks the region and reports coverage and field evidence.
A local file has unknown freshness. Inspect the capture date separately.
Replay reads the retained snapshot. The test executes the reviewed plan
again and exits 3 on a changed price or unresolved result. It rejects a
missing or different plan. Use a fresh baseline after changing the plan.
Use a local baseline without an explicit base URL, navigation or network
capture. The local plan cannot be combined with a network grant or a base
URL. For an agent, launch `mcp --job phone/job.json --plan phone/plan.json
--param region=DE` and call `run_job` with the job name and version.
The host fixes the plan and public inputs for up to eight runs.

## Bound the session

In a combined HTTP and DOM build the host can replace the file with
`--url URL --allow-network`. A successful open applies the
[batch grant](README.md#try-an-explicitly-granted-online-plan) including
robots checks, one origin, GET only and five requests total. Full navigation
replaces the worker while retaining the scoped jar. A tool cannot choose
a URL, selector, file, form value, script or new limit. Discovery makes no
requests.

Use `--idle-seconds 1..300` to limit the time to the next command and
`--seconds 1..1800` to limit the entire session. Both default to their
maximum. For example, `--idle-seconds 30 --seconds 120` allows 30 seconds
between commands and at most two minutes in total, including startup and
discovery. A successful session command starts a new idle period. Partial
lines, errors, MCP discovery and page scripts do not extend it.

Opening the page has a separate 20-second limit. Each action can take
up to ten seconds or fifteen for an explicit wait. The total deadline,
worker limits and shorter network timeouts still apply. The session can
stay open while you read a result without extending a pending request.

Each page accepts at most 128 frames, 128 KiB per
frame, 32 steps and under 16 KiB per observation before protocol wrapping.
Use one writer per pipe or serialize whole frames in the host.

Keep the owner in the foreground. An independent shell command cannot
recover JavaScript state from saved HTML. A named background process would
need private local IPC, peer checks, workspace ownership, a lock for writers,
idle expiry and recovery after a crash. A host that can keep two pipes open
already gets continuity, explicit ownership and automatic cleanup. Defer
separate shell attachment until a host needs it enough to justify the extra
lifetime and privileges. There is no session listener or shared profile.

## Compare the costs

Run `python3 cli/dom/session_cost.py PATH_TO_SKRAPE_FIXTURE` on the combined
test build with `tiktoken==0.14.0` and the public `o200k_base` tokenizer
cached locally. The script runs only against the synthetic loopback shop.
In an earlier build without observation references, five macOS ARM64 pairs per path each made one robots request, one navigation
and one quote request. The batch consumed zero stdin bytes and returned
1,117 bytes. Nine JSON Lines commands consumed 693 bytes and returned 1,794.
Median tokens in the replies were 396 and 642 respectively. Random handles
and test ports can change the counts. The script sums the raw response
lines a client could supply as model input. It excludes command arguments,
tool definitions, prompts, agent reasoning and retries. This is a local
transport measurement. Actual agent discovery and end-to-end costs need
the separate [agent evaluation](https://github.com/skrapeit/skrape.it/issues/420).
