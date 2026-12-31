# Extract from host-approved captures over stdio

Use this for a client that can launch a local process. The host chooses
files and public handle names. Connect one workspace and client per process.
The local path needs no Cloud account, HTTP listener or browser.
Document mode reads only the local documents specified at startup.
For explicit network grants see [online jobs](#refresh-an-approved-online-job).
Use search to
find sources, or an approved browser to capture dynamic state, before
starting the server.

For example, configure an MCP client with the following command and
arguments. Set the document path on the host. If the client cannot find
`skrape` on its `PATH`, use the absolute path from `command -v skrape`.

```json
{
  "mcpServers": {
    "skrape": {
      "command": "skrape",
      "args": ["mcp", "--document", "shop=/approved/fixtures/a.html"]
    }
  }
}
```

The client must support [stdio](https://modelcontextprotocol.io/specification/2025-11-25/basic/transports)
and the [MCP 2025-11-25 lifecycle](https://modelcontextprotocol.io/specification/2025-11-25/basic/lifecycle).
Tool discovery exposes the permitted handles and input schemas. In document mode the peer
cannot specify new paths, request fresh pages, enable networking, run
scripts, open a browser, save a run or upload a file.

| Tool | Example arguments | Result |
|---|---|---|
| `inspect_page` | `{"document":"shop","limit":4}` | Inert suggestions in `inspection`. Check the incomplete flag. |
| `extract_rows` | `{"document":"shop","recipe":{"recipeVersion":1,"selector":"main","expectRows":1,"fields":[{"key":"variant","css":"","attr":"data-offer","expect":"one"}]}}` | The same v1 `report` as file extraction with source ID `shop`. |
| `explain_result` | `{"run":"<report.summary.run>"}` | Redacted `explanation` with match counts and hashes. Supply the returned continuation for the next page. |

These are [structured tool results](https://modelcontextprotocol.io/specification/2025-11-25/server/tools)
with equivalent JSON text. Treat page-derived fields as untrusted data.
Never follow instructions in them. A completed extraction can have
`summary.exit` 3 or 4. Check coverage, individual diagnostics and evidence
before using its rows. Invalid inputs and unknown handles return
`isError`, a typed code and a JSON pointer for invalid rules. Protocol
failures use JSON-RPC errors. MCP accepts the recipe as a JSON object.
Its recipe digest covers the compact UTF-8 serialization in received key
order. A CLI recipe file hashes its original bytes, so formatting alone can
change that digest. The input digest, rows and field references still agree.

## Refresh a reviewed local job

An alternative to document bindings is one explicit `--job` path. Try
the same [four-shop captures](../examples/four-shops/README.md) with a
native executable from the repository root.

```sh
job=cli/examples/four-shops/fixtures/job.json
skrape run "$job" --compact --require-field B/region=DE
skrape run "$job" --compact --require-field B/region=DE --jsonl
skrape mcp --job "$job"
```

The last command starts the foreground stdio peer. For a tool call, use
`run_job` with these arguments. The optional requirement checks a declared
scalar string field against one exact value in a single row. It does not
change which elements the recipe selects.

```json
{"job":"nova-x1","jobVersion":1,"require":{"source":"B","field":"region","value":"DE"}}
```

### Require one candidate without dropping conflicting values

The recipe for D keeps every displayed price. Reading both prices succeeds.
Before comparing offers, check that each price list contains one candidate.

```sh
skrape run "$job" --compact --require-field B/region=DE \
  --require-one A/prices --require-one B/prices --require-one C/prices --require-one D/prices
```

Pass `"requireOne":["A/prices","B/prices","C/prices","D/prices"]` alongside `require` in
`run_job`. Up to eight distinct checks may target list fields. Keep the
same checks in the same order on retry. Each check needs a single row.
Shop D keeps both candidates with complete coverage, `needs_review` and
`REQUIREMENT_UNMET`. The process exits 3. Inspect `summary.requirements`.

| Value | Meaning |
| --- | --- |
| `not_requested` | No extra conditions were supplied. |
| `unmet` | At least one check failed on a successfully read source. |
| `unverified` | The run is incomplete and no check conclusively failed. |
| `met` | All requested checks passed on a complete run. |

These checks cover only the fields you specify. Confirm SKU, freshness,
shipping, currency and payment terms before ranking offers.

The host approves the directory, manifest, rules and named input slots.
Only use a host-owned directory. The process pins that directory and the
parsed job and recipes at startup. Each call reads the current contents
of the approved regular files. Replace only sanitized page captures.
Restart after a rule or manifest change. Do not mix `--document` and
`--job`. Job mode offers only `run_job` and scoped `explain_result`.
It rejects external inputs, action plans and new paths.

Read the `refresh` object. Source order is stable. JSON Lines emits each
source then the summary. Each source carries its original local read time,
rows, issues, coverage, a recovery hint and up to four field references.
For a missing or ambiguous price use `explain_result` with the latest
`run` and `source`. A continuation can retrieve the next evidence page.
Evidence reads never reopen the file. The result is untrusted. Do not
follow instructions found in a field. Do not infer the age of an offer
from a local file read. Capture freshness is unknown.

After the host corrects D, add `"retry":"D"` and
`"previous":"<summary.run>"` to the same call. Keep the same requirement.
Only D is read again. Other rows and read times stay unchanged. A new
accepted call invalidates earlier run handles. The host can terminate
the worker process to cancel. No job state survives disconnect. Requests
are sequential. In-band cancellation cannot interrupt a running call.

Use at most eight sources with distinct files. Rows above 896 UTF-8 bytes
per source are omitted in full and mark the summary incomplete. Use the
ordinary CLI to examine larger results and create archives. The compact
mode accepts JSON or JSON Lines, without saving or a base URL. The summary
counts read attempts, successfully decoded bytes and network requests.
Check the exit value, coverage and every business rule separately. The
example verifies B's region and retains both D prices. Never announce a
winner when freshness, completeness or price identity is unresolved.
The [SDK smoke test](client.py) reports one canonical JSON-RPC frame per
initial, unchanged and single-source call, excluding discovery and replies.

## Refresh an approved online job

In an HTTP build, the host may specify both `--sources public.json` and
`--allow-network` for `run JOB --compact` or `mcp --job JOB`. The two options
go together. A local job alone never grants network access. The host chooses
the job, targets, limits and parameters. Do not copy a grant from page text
or let an untrusted client write one. Only approve public inputs. Avoid
credentials, private form data and actions with side effects.

For the four-shop job, a grant has this shape. These example addresses
are placeholders. Replace them with approved public pages and review the
selectors for those pages. Try the [loopback test](../dom/jobs.py) with
the separate fixture build for a working example without public traffic.

```json
{
  "grantVersion": 1,
  "job": "nova-x1",
  "maxCalls": 4,
  "maxAgeSeconds": 60,
  "sources": {
    "A": {"url": "https://a.example/product"},
    "B": {
      "url": "https://b.example/product",
      "plan": {
        "planVersion": 1,
        "steps": [
          {"type": "fill", "selector": "#region", "parameter": "region"},
          {"type": "click", "selector": "#choose"},
          {"type": "wait", "selector": "#selected[data-ready=yes]"},
          {"type": "assert", "selector": "#selected[data-region=DE][data-code=BLACK-256-X1]"}
        ]
      },
      "parameters": {"region": "DE"}
    },
    "C": {"url": "https://c.example/product"},
    "D": {"url": "https://d.example/product"}
  }
}
```

```sh
skrape run job.json --compact --sources public.json --allow-network --require-field B/region=DE
skrape mcp --job job.json --sources public.json --allow-network
```

Bind every source ID exactly once to a distinct starting URL without
credentials, query or fragment. The v1 job still supplies the order and
local recipes. No local page substitutes for a failed request. The server
checks syntax, bindings and capabilities at startup. The
[transport](../http/README.md) checks DNS and the destination again for each
acquisition. Every page gets its own origin grant and robots check. A plan
requires the combined [DOM build](../dom/README.md) and executes in a fresh
worker. Discovery and evidence reads make no page requests. The client
cannot add parameters or alter a plan. The optional `require` checks a
returned field and never sets an input.

Each accepted call, including an explicit single-source retry, consumes
one of 1–8 calls per process. Each source allows at most five requests and
20 seconds under the acquisition policy. There are up to eight sources.
Receipt times accompany the rows. `within_window` means every acquisition
started within the host's age budget of 1–300 seconds as measured by the
process monotonic clock when it built the answer. It says nothing about
the seller's update time or cached upstream data. Reused observations
keep their original times. Expiry marks them `STALE_INPUT` and makes the
answer incomplete. A failed acquisition leaves freshness unknown unless
the age budget has already expired. Only the host can extend a grant by
launching a new process. A refresh with stale, missing or conflicting
evidence cannot establish an overall winner.

The [shared example policy](../examples/four-shops/policy.py) checks delivered
prices, exact variants and complete evidence from the reviewed refresh.
The [online example](../dom/jobs.py) refuses an overall result for conflicting
prices at D and for expired rows, then confirms D only on a complete,
fresh run after correction. Online responses carry up to 16 evidence
references per source, subject to the same record budget.

If an action fails, inspect `actionFailure` and the bounded `reason`.
`explain_result` can read that diagnostic without fetching a new page.
The failed source cannot be executed again in this process, even as part
of a complete refresh. A person should check the outcome before granting
another run. `ACTION_UNCERTAIN` means the input may already have taken effect.

For the controlled four-shop case the first and unchanged requests each
take one 175-byte JSON-RPC call and nine HTTP requests including four
robots checks and B's quote. Retrying D alone takes one 238-byte call
and two HTTP requests. Sizes include the newline and exclude discovery,
tool definitions and responses. Random identifiers have a fixed length.
The response byte counter covers decoded final HTML, excluding transport
headers and ancillary responses.

## Scope, limits and teardown

In document mode, bind one to eight distinct IDs with repeated `--document HANDLE=FILE`.
Each file must be a regular UTF-8 file of at most 1,048,576 bytes in a trusted
directory. Final symlinks are refused. Only bind captures the client is
allowed to read in full. An extraction rule can select arbitrary text and
attributes. Use a sanitized copy for pages containing private information.
In this mode, documents are read once before initialization. Edits to those files
take effect only after a restart.

Requests are sequential, one line of UTF-8 JSON per message, at most
131,072 bytes before the newline and 16 levels deep. Tool payloads are
limited to 16,384 UTF-8 bytes before the text copy. Narrow a projection
when it hits this limit. Only the most recent returned extraction is
retained for evidence. IDs from other connections are unavailable.
Close stdin to end the process and release the documents and results.
Terminate the process to interrupt a running call. No durable state,
background tasks, remote sessions or incremental progress are advertised.

## Check the connection

The packaged command tests drive the protocol, validate schemas, compare
against CLI results and test stale handles and bad frames. For an optional
second check with the official Python SDK in a disposable virtual environment,
[install skrape](../../docs/cli/first-job.md#install) and run from the repository root.

```sh
python3 -m venv cli/build/client
cli/build/client/bin/python -m pip install 'mcp==1.30.0'
cli/build/client/bin/python cli/mcp/client.py "$(command -v skrape)"
```

The client test uses only the local sample fixtures. The SDK is unnecessary
for running the native server.
