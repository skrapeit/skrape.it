# Extract from host-approved captures over stdio

Use this for a client that can launch a local process. The host chooses
files and public handle names. Connect one workspace and client per process.
There is no Cloud service, account, HTTP listener or browser. Even an HTTP
build only reads the local documents specified at startup. Use search to
find sources, or an approved browser to capture dynamic state, before
starting the server.

For example, configure an MCP client with the following command and
arguments. Replace the two paths with absolute paths on the host.

```json
{
  "mcpServers": {
    "skrape": {
      "command": "/approved/bin/skrape",
      "args": ["mcp", "--document", "shop=/approved/fixtures/a.html"]
    }
  }
}
```

The client must support [stdio](https://modelcontextprotocol.io/specification/2025-11-25/basic/transports)
and the [MCP 2025-11-25 lifecycle](https://modelcontextprotocol.io/specification/2025-11-25/basic/lifecycle).
Tool discovery exposes the permitted handles and input schemas. The peer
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

## Scope, limits and teardown

Bind one to eight distinct IDs with repeated `--document HANDLE=FILE`.
Each file must be a regular UTF-8 file of at most 65,536 bytes in a trusted
directory. Final symlinks are refused. Only bind captures the client is
allowed to read in full. An extraction rule can select arbitrary text and
attributes. Use a sanitized copy for pages containing private information.
All documents are read once before initialization. Edits to those files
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
run the following from the repository root after setting `binary` via the
[build instructions](../README.md#build-and-try-it).

```sh
python3 -m venv cli/build/client
cli/build/client/bin/python -m pip install 'mcp==1.30.0'
cli/build/client/bin/python cli/mcp/client.py "$binary"
```

The client test uses only the local sample page. The SDK is unnecessary
for running the native server.
