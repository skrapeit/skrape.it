# Run skrape as a local MCP server

The Model Context Protocol (MCP) lets an assistant call tools. Your client
starts the skrape CLI as a local process and exchanges messages over standard
input and output (stdio). No hosted account is needed.

## Start with one task

1. [Prepare a sample job](compare.md#check-the-job) or choose a saved HTML file.
2. [Configure your client](#configure-your-client) with the absolute path and the access it needs.
3. Ask the assistant to run the job and explain one field. Compare the returned matches with the input.

A **job** fixes the sources and rules up front. A **page** lets the assistant
explore a specific input. Choose one mode per server entry. Use separate names
to offer several modes in the same client.

| Start with | Tools | Choose it for |
| --- | --- | --- |
| [A local job](#run-a-local-job) | `run_job`, `explain_result` | Repeat a comparison and trace a field |
| [A saved page](#bind-one-saved-page) | `inspect_page`, `extract_rows`, `explain_result` | Explore selectors on a capture |
| [A domBrowser plan](#replay-a-dombrowser-plan) | `run_job`, `explain_result` | Repeat clicks and waits on a saved page |
| [An HTTP job](#refresh-public-pages) | `run_job`, `explain_result` | Refresh approved pages, with a plan where needed |
| [Interactive sessions](#work-with-named-pages) | `browser_session` | Decide the next step from the current state |

## Configure your client

Choose [Claude Code](#claude-code), [Claude Desktop](#claude-desktop)
or [Codex and OpenCode](#codex-and-opencode). The same job works in all four.

Use absolute paths on the machine that starts the server. With
[skrape installed](first-job.md#install), use `skrape` as the command.
With [npx](distribution.md#npm-and-npx), put `--yes` and
`@skrapeit/cli@0.2.0` before the skrape arguments. The first launch
downloads the pinned CLI. Merge the entry into your existing configuration.

## Run a local job

Use the [four-shop example](compare.md#check-the-job) or a job you have
reviewed. Check the files and recipes it names. Use the absolute path to
`job.json` in your client's stdio configuration.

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

Try this prompt with the four-shop example.

> Run the saved nova-x1 job, version 1. Compare delivered prices for the
> black 256 GB model in Germany. Explain which offers you excluded and
> show the evidence for shop D. Use only the saved inputs.

Expect four sources. A wins at €499 delivered. B costs €501.90 with shipping.
C is a different variant and D has conflicting prices. To verify the evidence,
call `run_job` with `{"job":"nova-x1","jobVersion":1}`, then `explain_result`
with the returned `summary.run` as `run` and `"D"` as `source`.

In the [MCP Registry](https://registry.modelcontextprotocol.io/?q=io.github.skrapeit%2Fskrape),
select `io.github.skrapeit/skrape` to bind a local job with an optional plan.
Leave the plan and parameters empty for the four shops. Restart after
changing a recipe or manifest. Remove the entry and restart to revoke access.

## Claude Code

Open the project where you want to use skrape. With the
[four-shop sample](compare.md#check-the-job) in `shops/` and `skrape`
installed, run these commands from the project root.

```sh
claude mcp add --transport stdio --scope local skrape -- skrape mcp --job "$PWD/shops/job.json"
claude mcp get skrape
```

For npx, replace the `skrape` **after** `--` with `npx --yes @skrapeit/cli@0.2.0`.
The first `skrape` is the server name. [Local scope](https://code.claude.com/docs/en/mcp)
keeps this registration private to you in this project. It does not create
a shared `.mcp.json`.

Check for `Connected`, start Claude Code in this project and open `/mcp`.
Try the [comparison prompt](#run-a-local-job) and review tool calls before
approving them. To disconnect, run `claude mcp remove --scope local skrape`
in the same project and check `claude mcp list`. For other modes, use the
name from the registration command in both `get` and `remove`. For example,
to disconnect live sessions, run `claude mcp remove --scope local skrape_live`.

## Claude Desktop

On Apple Silicon, open **Settings → Developer → Edit Config** in
[Claude Desktop](https://modelcontextprotocol.io/docs/develop/connect-local-servers).
The macOS configuration file is
`~/Library/Application Support/Claude/claude_desktop_config.json`.

1. Copy the [local job JSON](#run-a-local-job). If `mcpServers` already
   exists, merge just the `skrape` entry. Preserve your other servers.
2. Set the absolute path to `job.json`. If Desktop cannot find `npx` or
   `skrape`, set `command` to the path printed by `command -v npx` or
   `command -v skrape`. Keep each argument separate.
3. Quit Claude Desktop completely and reopen it. Check the tools menu for
   `run_job` and `explain_result`, then try the [comparison prompt](#run-a-local-job).
4. To disconnect, remove only the entry you added (`skrape` for this job)
   and restart the app.

The server runs on your Mac. Tool results enter the conversation, so use
only inputs you are comfortable sharing with Claude.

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

## Replay a domBrowser plan

Use a plan when a saved page needs the same actions every time. Copy the
[session sample](sessions.md#start-a-shell) into an empty directory.
With the npm sample from [Compare four shops](compare.md#check-the-job),
copy `node_modules/@skrapeit/cli-*/payload/shop-b*` instead.
Save this as `phone.json` beside the three files.

```json
{
  "jobVersion": 1,
  "id": "phone",
  "sources": [{"id": "shop", "file": "shop-b.html", "recipe": "shop-b-recipe.json"}]
}
```

```sh
skrape mcp --job /absolute/path/to/phone.json \
  --plan /absolute/path/to/shop-b.json --param region=DE
```

Ask the agent to call `run_job` with `{"job":"phone","jobVersion":1}`.
The plan fills the region, presses Enter, clicks the black variant, waits
and checks the result. Expect `BLACK-256-X1`, `DE` and `48900` cents with
zero page requests. The local plan requires exactly one source. Supply
one `--param` per public input. Never put secrets in these arguments.

## Refresh public pages

Start from a reviewed job. Create a host-owned
[grant file](../../cli/mcp/README.md#refresh-an-approved-online-job)
that binds every source to a public starting URL and limits calls and age.
Use HTTP for static HTML. Add a plan and its parameters to individual
sources that need JavaScript. Review the origins, recipes and steps together.

```sh
skrape mcp --job /absolute/path/to/shops/job.json \
  --sources /absolute/path/to/public.json --allow-network
```

Discovery makes no page requests. A valid `run_job` can now contact the
approved origins. The model cannot change URLs or actions. Keep the grant
outside directories the agent can write. Remove both network arguments
and restart to return to saved inputs.

## Work with named pages

Open two independent copies of the [sample](#replay-a-dombrowser-plan).
A single server can expose up to four pages sharing one recipe and plan.

```sh
skrape shell --mcp --page A=/absolute/path/to/shop-b.html \
  --page B=/absolute/path/to/shop-b.html --recipe /absolute/path/to/shop-b-recipe.json \
  --plan /absolute/path/to/shop-b.json --param region=DE
```

1. Call `browser_session` with `{"op":"sessions"}`, then
   `{"op":"open","name":"A"}` and the same for B.
2. Keep the returned `session` and latest `revision` for each page.
   Send both as `session` and `ifRevision` on every later call.
3. Use `inspect` on A. Run `act` once for each approved `step` from 1 to 5.
   Wait for each reply. A stale revision is rejected.
4. Call `extract` on each page. A now shows 48900 cents. B still shows
   the original 39900 cents. Call `close` for each handle.

For a live session, replace a file binding with
`--url A=https://shop.example.org/product` using a reviewed public URL and
add `--allow-network`. Opening that name starts the request.
[Session limits and recovery](../../cli/dom/session.md#bound-the-session)
apply per process and page.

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

[CLI skill](../../skills/skrape-cli/SKILL.md) · [Kotlin skill](../../skills/skrapeit/SKILL.md) · [MCP reference](../../cli/mcp/README.md)
