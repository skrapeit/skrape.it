# Give an agent a local MCP tool

Use the [native CLI](first-job.md) as a local Model Context Protocol server.
The host chooses the files and starts a process. The agent gets named
handles and typed tools over standard input and output.

This server runs on your machine. It needs no Cloud account. Use the
[CLI](README.md) directly for a script or the stdio server when an MCP host
should choose among approved operations.

## Choose the integration

- **Shell access** — [install skrape](first-job.md#install) and add the
  [CLI skill](../../skills/skrape-cli/SKILL.md) to a trusted project if the agent
  needs help choosing commands. The [Kotlin skill](../../skills/skrapeit/SKILL.md)
  is for writing application code.
- **Local MCP** — register a command with an explicit input. Use a single
  document for inspection, a job for repeatable comparisons or a session for
  reviewed interactions. The CLI starts when the client connects.

The [npm launcher](distribution.md#npm-and-npx) and desktop bundles are under
test. The examples below use the installed `skrape` command.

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

## Compare four shops

Try the [four-source recipe](compare.md) first. Bind a [reviewed job](../../cli/mcp/README.md#refresh-a-reviewed-local-job)
with `mcp --job` instead of binding a document. The agent can refresh all
sources with one `run_job` call, then retry a failed source. Two prices
on the same variant need a decision. A complete extraction alone gives
no basis for picking the cheaper one.

The host can grant [specific public origins](../../cli/mcp/README.md#refresh-an-approved-online-job)
or start an [isolated browser session](../../cli/dom/session.md#connect-a-client)
with approved steps. Those are separate launch modes. A page cannot grant
itself additional permissions.

[Agent Skill for shells](../../skills/skrape-cli/SKILL.md) · [MCP reference](../../cli/mcp/README.md)
