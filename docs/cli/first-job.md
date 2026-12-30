# Run the native CLI

The `skrape` preview reads HTML and returns JSON. It runs locally on
macOS ARM64 and glibc Linux x64. Public downloads are in preparation.
[Build from source](../../cli/README.md#build-and-try-it) and keep
the `binary` variable from the build instructions. No JVM or browser
installation is needed to run it.

## Extract a value

```sh
"$binary" capabilities --json
printf '<h1>Black Nova X1</h1>' | "$binary" extract - --css h1 --one
```

Look for `{"value":"Black Nova X1"}` in the result. The command checks
that exactly one heading matches. Use a [recipe](../2.0/clients.md#native-cli)
to collect several fields from each row.

## Save a result and check tomorrow’s page

Run this from the repository root in a directory where `baseline` is new.
The fixtures include a shop and an event listing.

```sh
job=cli/contracts/regression/job.json
"$binary" validate "$job"
"$binary" run "$job" --save baseline --save-inputs
"$binary" explain baseline --source Shop
"$binary" replay baseline --offline
"$binary" test "$job" --against baseline --key id
```

`explain` identifies the rule and matches behind a field. `replay` checks
the saved bytes. `test` reads the current files and compares rows by ID.
A changed price makes the test exit 3. Use a fresh name for each baseline.
Only save complete inputs with permission. Keep the matching executable.

## Choose a source

| Where the data is | What to use |
| --- | --- |
| A file or an existing browser session | [Read a capture](../../cli/handoff/README.md) |
| The initial HTTP response | [Extract a public URL](../../cli/http/README.md) with an explicit network grant |
| Several pages that need separate decisions | [Open named pages in one terminal](../../cli/dom/session.md#two-sessions-in-one-terminal) |
| A quote after selecting an option | [Run a DOM plan](../../cli/dom/README.md#run-a-plan-on-one-offline-document) or [keep a session open](../../cli/dom/session.md) |
| Several known layouts | [Run one job over four shops](../../cli/examples/four-shops/README.md) |

The default build is offline. The [combined build](../../cli/dom/README.md)
adds HTTP and an isolated browser. Check `network`, `dom.reason` and
`dom.session` in the executable’s capabilities. No command silently switches
engines when rendering fails.

[Command reference](../../cli/README.md) · [Local MCP](local-mcp.md) · [CLI roadmap](roadmap.md)
