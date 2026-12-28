# Compare one phone across four shops

Find the cheapest confirmed delivered price of one new black Nova X1,
256 GB, in Germany. The four shops and captures are fictional. All inputs
are local. The [job](fixtures/job.json) names a v1 recipe for each layout.
The only parser is the packaged `skrape` binary. The example uses Python 3
with the project's contract validators to apply a shopping policy to the rows.

From the repository root set `binary` as in the
[build instructions](../../README.md#build-and-try-it). Pick a new output
directory. Saving retains all four HTML documents. Use trusted local
fixtures, recipes and archives. Treat page values in the output as data.

```sh
example=cli/examples/four-shops
python3 -m venv cli/contracts/build/venv
python=cli/contracts/build/venv/bin/python
"$python" -m pip install --only-binary=:all: -r cli/contracts/requirements.txt
"$python" "$example/compare.py" --binary "$binary" --save nova
"$binary" explain nova --source D
"$python" "$example/compare.py" --binary "$binary" --replay nova
```

Both comparisons print the same report and exit 3 because D is unresolved.
The extraction itself succeeds. D's recipe requests every candidate so the
host can show both with evidence. A missing page or failed rule is also
unresolved. Reporting the best confirmed offer does not prove that no
unresolved shop could undercut it.

| Shop | Reviewed identifiers | Observed EUR | Decision |
|---|---|---|---|
| A | NX1-256-BK | 499.00 + 0.00 | Cheapest confirmed. The 9.99 case sits outside the phone row. |
| B | BLACK-256-X1 | 489.00 + 12.90 | Confirmed at 501.90 in the supplied rendered capture. The raw page has only a case until JavaScript runs. |
| C | C256 required, C128 found | 399.00 + 0.00 | Excluded. It has 128 GB. |
| D | D-42 | 469.00 or 519.00 + 4.90 | Unresolved. No basis to choose a price. |

The mapping in [compare.py](compare.py) is an explicit assumption about
these shops. Every confirmed row must also match region, currency, quantity,
unit, condition, availability and public full-payment terms. Membership
and installment offers cannot win. Only unsigned decimal euros with up to
two fractional digits and a period separator are supported. Computation
and ranking use integer cents. Only explicit zero shipping counts as free.
The report contains observed fields, decisions, diagnostics, the run ID and
evidence references such as `D/1/prices/2`. Inspect the saved run with
`explain` for the corresponding rule and match. The host writes the exact report with the policy version and run ID to
`comparison.json` in the archive. Replay verifies the full result against
this file after the CLI has verified the extraction. Preserve the matching
CLI and policy version. Local consistency checks cannot establish authenticity.

## Correct one input and check the result

```sh
work=$(mktemp -d)
cp -R "$example/fixtures" "$work/pages"
cp "$work/pages/d-corrected.html" "$work/pages/d.html"
"$python" "$example/compare.py" --binary "$binary" --job "$work/pages/job.json" --save "$work/corrected"
SKRAPE="$binary" "$python" "$example/test_comparison.py" -v
```

D now wins at 473.90 and the comparison exits 0. Ties return all winners in
job order. Exit 4 means there are no confirmed offers. Exit 2 means the
comparison could not run, for example after an archive integrity failure.
A run with a missing page cannot be replayed from complete snapshots.

The regression test moves A's price to a new selector, then repairs its
recipe on those same bytes, then raises the price with the new recipe
held fixed. Each step has its own archive. Source and recipe digests show
which input changed. A broken selector never becomes a price drop.
