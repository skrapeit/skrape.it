# Native CLI

Use `skrape` to turn HTML into JSON from a terminal, script or CI job.
Start with a CSS selector. When you need several fields or sites, save the
rules as data. A [local MCP client](local-mcp.md) can run the same job.

The **0.2.0 Developer Preview** includes HTTP, domBrowser, sessions and
local MCP in one executable. It runs on Apple Silicon and glibc Linux x64
without a JDK, browser or account.

```sh
brew install skrape-it/tap/skrape
```

[Run your first command](first-job.md#extract-a-value) · [Linux archive and host requirements](distribution.md)

## From one field to a repeatable job

1. **Explore.** [Read a single value](first-job.md#extract-a-value) from a saved page or URL.
2. **Make it repeatable.** Describe one row and its fields in a [recipe](#choose-the-rule). A job pairs each source with a recipe.
3. **Check the result.** [Save and replay](#save-evidence-and-replay) a run so you can explain a value later.

If a script creates the field, add a [browser action](browser.md) before extraction.
For a sequence that changes as you go, use a [session](sessions.md).

## Choose a command

| Goal | Start with | What to check |
| --- | --- | --- |
| Discover supported features | `skrape capabilities --json` | The actual binary and host |
| Explore saved HTML | `skrape inspect` | Candidate scopes and selectors |
| Read one field or several rows | `skrape extract` | Match counts and field types |
| Check a rule before a run | `skrape validate` | Validation diagnostics |
| Evaluate named sources together | `skrape run` | Each source and the final summary |
| Understand a saved value | `skrape explain` | Field references and competing matches |
| Verify saved inputs again | `skrape replay RUN --offline` | Input availability and runtime compatibility |
| Decide between browser actions | `skrape session` or `skrape shell` | The current page and revision |
| Give tools to an agent | `skrape mcp` | Documents, jobs or actions granted by the host |

[Install and run](first-job.md) · [Session controls](sessions.md) · [Full command reference](../../cli/README.md)

## Choose the input

Start with a file or stdin. A capture from another browser keeps the page state
that the user already chose. When a fresh request is necessary, grant the origin
for that invocation. Use [domBrowser](browser.md) when a script or action must
change the DOM before selection. Use an existing browser for pixel layout or an
authenticated tab and [hand over the resulting HTML](../../cli/handoff/README.md).

## Choose the rule

- **One field.** `--css` selects a single result. `--attr` reads an attribute,
  `--type` requests a conversion and `--key` names the field.
- **Recipe.** A row selector sets the scope. Each field is read relative to that
  row. Declare the expected counts so missing and duplicate values are visible.
- **Job.** Bind named sources to recipes. Different page structures can produce
  the same output columns. Validate the job before reading inputs.
- **Plan.** Specify the browser actions that produce the input. Plans change the
  page. Recipes read it. Keep the two separate so a saved snapshot can be tested
  without repeating an action.

## Interpret the result

Use JSON for one report, `--jsonl` for a stream of source records and a summary,
and `--table` for a terminal. Keep stdout separate from diagnostic output on stderr.
For extraction jobs, check the process status as well as the rows.

| Exit | Meaning | Caller action |
| --- | --- | --- |
| `0` | All sources succeeded | Check application-specific constraints |
| `2` | The command failed before execution | Correct the inputs, grants or missing capabilities |
| `3` | Only some sources succeeded | Inspect unresolved sources before using the result |
| `4` | No source succeeded or output failed | Check diagnostics and the output destination |

## Save evidence and replay

`--save DIR` writes a run into a new directory. Include `--save-inputs` only when
retaining the page is permitted. Extracted rows can still contain sensitive data.
Keep the original executable with the run. `explain` traces fields to matches.
Offline replay reads the saved input and evaluates the rule again. It cannot
recover an unsaved page or prove that a live site still has the same value.

[Compare four shops and replay the result](compare.md) ·
[Upgrade a saved workflow](distribution.md#upgrade-and-replay) ·
[CLI roadmap](roadmap.md)
