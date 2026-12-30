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

The foreground prompt opens one page. Paste these commands within the
20-second budget.

```text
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

For a known comparison use [one job](../mcp/README.md#refresh-an-approved-online-job).
When each page needs separate decisions, start one process per page.
The [two-session example](two_sessions.py) needs Python 3 and the DOM build.
Run it from the repository root or use `python3 two_sessions.py` in the
unpacked combined archive.

```sh
python3 cli/dom/two_sessions.py "$binary"
```

```text
A after selection 48900
B before selection 39900
B after A closed 48900
```

The example opens two copies of Shop B. Only A chooses the black phone.
B still shows the initial 128 GB variant. Close A, then select the same
phone in B. Each pipe has its own handle and revision. Wait for the reply
on that pipe before sending another command. Closing the pipe releases
its worker even if the script exits early. For manual interaction, use
one terminal pane per prompt.

## Connect a client

Add `--jsonl` for one command per UTF-8 line. Start with `{"op":"open"}`.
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

* `inspect` shows remaining plan steps and current match counts. A null count
  means the target cannot be checked within limits. Step numbers are stable
  indices into the host plan. Each observation expires on the next action.
* `act` reports the new revision and changed field names. Every result
  belongs to the current revision. On `STALE_REVISION` coordinate with the
  other writer before deciding whether further interaction is appropriate.
* `extract` reads the cached row, field evidence and diagnostic codes. An
  inspect, read or export does not execute scripts or request a new quote.
* `export` returns the reviewed recipe and a v1 plan of successful steps
  in execution order. Save `bundle.plan` and `bundle.recipe` separately.
  Bind parameters again at execution. It exports no live handle, page
  content, cookies, observations or form bindings. Use public selectors
  and public inputs only. A page can reflect entered data into fields.
* `close`, EOF, interrupts and deadlines release the worker. A dropped
  connection or interruption during an action leaves completion unknown.
  Never retry a mutation automatically. For a terminal action error, expect
  a final diagnostic such as `ACTION_UNCERTAIN` and exit 4. A signal exits
  with 128 plus its number. An idle expiry gives `SESSION_EXPIRED` on stderr.

For a regression pair, use the public [page](shop-b.html) with the exported
rules. The same fixture must pass with DE and fail with XX. The rejected
region cannot obtain a ready quote. [The test](live.py) exercises both paths
with the actual export. Keep real form state out of shared fixtures.

```sh
"$binary" extract --engine dom cli/dom/shop-b.html --plan plan.json --recipe recipe.json --param region=DE
"$binary" extract --engine dom cli/dom/shop-b.html --plan plan.json --recipe recipe.json --param region=XX
```

## Bound the session

In a combined HTTP and DOM build the host can replace the file with
`--url URL --allow-network`. A successful open applies the
[batch grant](README.md#try-an-explicitly-granted-online-plan) including
robots checks, one origin, GET only and five requests total. Full navigation
replaces the worker while retaining the scoped jar. A tool cannot choose
a URL, selector, file, form value, script or new limit. Discovery makes no
requests. The host may shorten the 20-second lifetime with `--seconds 1..20`.
This includes idle time. Sessions accept at most 128 frames, 128 KiB per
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
In five macOS ARM64 pairs each path made one robots request, one navigation
and one quote request. The batch consumed zero stdin bytes and returned
1,117 bytes. Nine JSON Lines commands consumed 693 bytes and returned 1,794.
Median tokens in the replies were 396 and 642 respectively. Random handles
and test ports can change the counts. The script sums the raw response
lines a client could supply as model input. It excludes command arguments,
tool definitions, prompts, agent reasoning and retries. This is a local
transport measurement. Actual agent discovery and end-to-end costs need
the separate [agent evaluation](https://github.com/skrapeit/skrape.it/issues/420).
