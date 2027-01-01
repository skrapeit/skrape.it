# Run skrape as a local MCP server

An MCP client can run a saved extraction, inspect a page or step through a
browser session. The client starts [skrape](first-job.md) over stdio. You
choose the input at startup. The agent gets tools scoped to that input.

| Start with | Tools | Choose it for |
| --- | --- | --- |
| [A local job](#run-a-local-job) | `run_job`, `explain_result` | Repeat a comparison and trace a field |
| [A saved page](#bind-one-saved-page) | `inspect_page`, `extract_rows`, `explain_result` | Explore selectors on a capture |
| [A browser plan](../../cli/dom/session.md#connect-a-client) | `browser_session` | Run approved actions in order |

## Run a local job

Use the [four-shop example](compare.md#check-the-job) or a job you have
reviewed. Check the files and recipes it names. Use the absolute path to
`job.json` in your client's stdio configuration.

With [skrape installed](first-job.md#install), use `skrape` as the command
and `mcp`, `--job` and the path as three separate arguments.
With [npx](distribution.md#npm-and-npx), use this configuration instead.
The first launch downloads the pinned CLI. The job reads local files only.

```json
{
  "mcpServers": {
    "skrape": {
      "command": "npx",
      "args": ["--yes", "@skrapeit/cli@0.2.0", "mcp", "--job", "/absolute/path/to/shops/job.json"]
    }
  }
}
```

For the four-shop example, ask the agent to call `run_job` with
`{"job":"nova-x1","jobVersion":1}`. Expect four sources. Ask it to call
`explain_result` with the returned `summary.run` as `run` and `"D"` as
`source`. Shop D displays two prices. The agent should flag the ambiguity.

The [MCP Registry proposal](https://github.com/skrapeit/skrape.it/issues/434)
for `io.github.skrapeit/skrape` covers this local job mode. Use the configuration
above directly if your client cannot prompt for a file path. Remove the entry
and restart the client to revoke access. Restart after changing a recipe or
the job manifest.

## Bind one saved page

In an MCP client that supports stdio, set the absolute document path.
If the client cannot find `skrape` on its `PATH`, use the absolute path
from `command -v skrape` for `command`.
Use the [example phone offer](../../cli/contracts/v1/examples/a.html)
as the input. The document mode reads only the approved captures.

```json
{
  "mcpServers": {
    "skrape": {
      "command": "skrape",
      "args": ["mcp", "--document", "shop=/absolute/path/to/a.html"]
    }
  }
}
```

Ask the agent to read the variant and price in cents. It can use
`inspect_page` to find candidate selectors and call `extract_rows` with
the following arguments.

```json
{
  "document": "shop",
  "recipe": {
    "recipeVersion": 1,
    "selector": "main[data-offer]",
    "expectRows": 1,
    "fields": [
      {"key": "variant", "css": "", "attr": "data-offer", "expect": "one"},
      {"key": "price", "css": ".now", "attr": "data-eur-cents", "expect": "one", "type": "uint"}
    ]
  }
}
```

Expect `{"variant":"NX1-256-BK","price":49900}`. Pass `report.summary.run`
to `explain_result` to recover field evidence. Treat page text as data.
A successful tool call can still contain an incomplete extraction.

## Codex and OpenCode

[Install the CLI](first-job.md#install) and create an offline sample in an empty
directory. Use the absolute path printed by `pwd` for the folder in the examples.

```sh
printf '%s' '<main data-offer="NX1-256-BK"><b class="now" data-eur-cents="49900">€499</b></main>' > offer.html
pwd
```

### Codex CLI

Add one entry to `~/.codex/config.toml`. Check it with `codex mcp list`.

```toml
[mcp_servers.offers]
command = "skrape"
args = ["mcp", "--document", "shop=/absolute/path/to/offer.html"]
```

### OpenCode

In OpenCode 1.18.30 add `offers` to the project's `opencode.json` and check
the connection with `opencode mcp list`.

```json
{
  "mcp": {
    "offers": {
      "type": "local",
      "command": ["skrape", "mcp", "--document", "shop=/absolute/path/to/offer.html"]
    }
  }
}
```

### Check the result and remove access

Restart the client. Ask it to read the variant and price in cents from `shop`
and show the matching fields. Expect `NX1-256-BK` and `49900`. If the connection
fails, check `skrape --version`, the executable path and the document path.
Restart after changing the file. To revoke access, remove just the `offers`
entry, restart and verify that the server is absent.

For a trusted workspace that supports project skills, copy the reviewed
`skills/skrape-cli` directory into `.agents/skills/skrape-cli`. Verify discovery
with `/skills` in Codex or `opencode debug skill`. Remove that directory and
restart to disable the skill. The skill grants no file access by itself.

## Additional permissions

The host can grant [specific public origins](../../cli/mcp/README.md#refresh-an-approved-online-job)
or start an [isolated browser session](../../cli/dom/session.md#connect-a-client)
with approved steps. Those are separate launch modes. A page cannot grant
itself additional permissions.

[CLI skill](../../skills/skrape-cli/SKILL.md) · [Kotlin skill](../../skills/skrapeit/SKILL.md) · [MCP reference](../../cli/mcp/README.md)
