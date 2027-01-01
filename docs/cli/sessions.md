# Browser sessions in the CLI

A session keeps a DOM and JavaScript state alive between commands. Use it when the
next step depends on the current page. For a known sequence, run one
[plan](browser.md). For predictable reads across several inputs, use a job.

**One terminal is enough.** Give each page a name in a single shell.
Each open page has its own session. For simultaneous jobs, you can also run
separate CLI processes from the same terminal.

## One terminal, several pages

| Command | Lifetime | When to use it |
| --- | --- | --- |
| `skrape extract --engine dom` | One run | Apply the plan and return the final rows |
| `skrape session` | One live page until close or timeout | Inspect, act and read the result in steps |
| `skrape shell` | Up to four named pages in one process | Switch between independent pages sharing a reviewed plan and recipe |

[Install the CLI](first-job.md#install). Run `skrape capabilities --require session`
to check that the host supports worker isolation and executable temporary storage.

## Start a shell

With Homebrew, copy the sample files into an empty working directory.
With the Linux archive, skip this step and work in the extracted directory.

```sh
cp "$(brew --prefix skrape)"/libexec/shop-b* .
```

Give each page a name. Both pages start with the same offer and use the same
recipe and plan.

```sh
skrape shell --page A=shop-b.html --page B=shop-b.html \
  --recipe shop-b-recipe.json --plan shop-b.json --param region=DE
```

At the prompt, `open A` and `open B` create the sessions. `sessions` lists them.
`use A` sets the active page. `@B extract` reads B once and leaves A selected.
Each page has its own worker, cookies, revision, request budget and idle deadline.

## Inspect, act and verify

- `status` shows the confirmed revision and remaining budget. `inspect` examines
  the current document. `extract` applies the recipe without advancing the plan.
- `act 1` runs the first approved step. A click or wait is a step in the plan.
  Use the supplied step number. Each successful action consumes that permission.
- Read again after the action. Verify a field that identifies the new state.
  A selector that matched before the click can return stale content.
- `close A` releases one page. If it was selected, choose another explicitly.
  `quit` releases all workers. Separate shell processes can use different plans.

[Run the complete two-page exercise](../../cli/dom/session.md#two-sessions-in-one-terminal)
to see the state diverge. For a machine client use [JSON Lines or local MCP](../../cli/dom/session.md#connect-a-client).
Prompt output goes to stderr. Keep stdout available for JSON.

## What survives a restart?

A live session belongs to its process. Closing it discards the live JavaScript
state. Export a capture for an offline comparison or [save the steps as a job](../../cli/dom/session.md#save-the-steps-as-files)
to repeat the interaction. A saved capture cannot resume the worker.
