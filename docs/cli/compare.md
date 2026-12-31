# Compare four shops with the CLI

Compare offers for the same product and destination. Use the
[combined CLI build](first-job.md#build-from-source) or the local executable.
Set `binary` to its path. This recipe reads only the checked-in fixtures.

## Check the job

From the repository root, run the supplied job over four saved pages.
Use a fresh name for the output directory. Only retain HTML you have
permission to store.

```sh
job=cli/examples/four-shops/fixtures/job.json
"$binary" validate "$job"
"$binary" run "$job" --save offers --save-inputs
"$binary" explain offers --source D
"$binary" replay offers --offline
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
| C | Different model | Exclude |
| D | Two prices | Inspect both matches before accepting a price |

Use `explain` to inspect the competing fields in D. Rerunning `replay` reads the
retained inputs without contacting any shop. When a layout changes, keep the old
fixture and [test the revised rule](../../cli/README.md#validate-and-regression-test-local-fixtures)
against both versions.
