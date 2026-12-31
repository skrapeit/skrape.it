# Browser sessions in the CLI

A session keeps a DOM and JavaScript state alive between commands. Use it when the
next step depends on the current page. For a known sequence, run one
[plan](browser.md). For predictable reads across several inputs, use a job.

## One terminal, several pages

| Command | Lifetime | When to use it |
| --- | --- | --- |
| `extract --engine dom` | One run | Apply the plan and return the final rows |
| `session` | One live page until close or timeout | Inspect, act and read the result in steps |
| `shell` | Up to four named pages in one process | Switch between independent pages sharing a reviewed plan and recipe |

The combined build embeds the worker. Check `"$binary" capabilities --require session`
first. The CLI needs a writable location that permits execution and a supported
isolation mechanism. [Build the executable](first-job.md#build-from-source).

## Start a shell

Supply the names, documents, permitted actions and the output rule at launch.
From the repository root, open two independent copies of the same offline fixture.

```sh
"$binary" shell --page A=cli/dom/shop-b.html --page B=cli/dom/shop-b.html \
  --recipe cli/dom/shop-b-recipe.json --plan cli/dom/shop-b.json --param region=DE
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
