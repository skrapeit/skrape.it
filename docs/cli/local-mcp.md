# Give an agent a local MCP tool

Use the [native CLI](first-job.md) as a local Model Context Protocol server.
The host chooses the files and starts a process. The agent gets named
handles and typed tools over standard input and output.

This server runs on your machine. It needs no Cloud account. Use the
[CLI](README.md) directly for a script or the stdio server when an MCP host
should choose among approved operations.

## Bind one saved page

In an MCP client that supports stdio, replace both absolute paths.
After a Homebrew installation, `command -v skrape` prints the executable path.
For the Linux archive use the absolute path to the unpacked executable.
Use the [example phone offer](../../cli/contracts/v1/examples/a.html)
as the input. The document mode reads only the approved captures.

```json
{
  "mcpServers": {
    "skrape": {
      "command": "/absolute/path/to/skrape",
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
