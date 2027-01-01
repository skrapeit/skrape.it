# Compare four shops with the CLI

Use a job to collect the same fields from different page layouts.
Check whether each row represents a comparable offer before ranking prices.

**Example.** Find the cheapest new black Nova X1 with 256 GB, delivered to
Germany. The four shops are fictional. [Try the Agent Challenge](https://skrape.it/#challenge). [Install the CLI](first-job.md#install)
to run the saved pages offline. The job writes its evidence to your working directory.

## Check the job

With Homebrew, copy the sample files into an empty working directory.

```sh
cp -R "$(brew --prefix skrape)/libexec/shops" .
```

With the Linux archive, work in the extracted directory. It already contains
`shops/`. For an [npx MCP client](local-mcp.md#run-a-local-job), you can
get the same sample from npm in an empty directory.

```sh
npm install --no-save --ignore-scripts @skrapeit/cli@0.2.0
cp -R node_modules/@skrapeit/cli-*/payload/shops .
```

Run `pwd` and append `/shops/job.json` to get the absolute path for MCP.
For the CLI commands below, save each run to a fresh directory and only
retain HTML you have permission to store.

```sh
skrape validate shops/job.json
skrape run shops/job.json --save offers --save-inputs
skrape explain offers --source D
skrape replay offers --offline
```

[See the decision rules and assertions](../../cli/examples/four-shops/README.md).

## Separate coverage from a valid offer

A successful run reports `coverage: "complete"` and exit code `0` here.
That means the rules read all four sources. They deliberately preserve competing
values. Check the variant, currency, shipping and number of prices before ranking.

| Source | Observation | Decision |
| --- | --- | --- |
| A | €499 delivered | Lowest confirmed total |
| B | €489 plus €12.90 shipping | €501.90 delivered |
| C | €399 for 128 GB | Exclude the smaller variant |
| D | €469 and €519 plus €4.90 shipping | Inspect both matches before accepting a price |

**Result.** A wins at €499. Shop B’s advertised price is lower, but delivery
changes the order. The CLI extracts the fields. You or your agent apply the
comparison rules.

Use `explain` to inspect `D/1/prices/1` and `D/1/prices/2`. Both elements
matched `strong.ask`. Choosing the first would hide the conflicting value. Rerunning `replay` reads the
retained inputs without contacting any shop. When a layout changes, keep the old
fixture and [test the revised rule](../../cli/README.md#validate-and-regression-test-local-fixtures)
against both versions.
