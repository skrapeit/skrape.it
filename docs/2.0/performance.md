# How fast is domBrowser?

If the response already contains the data, [read the HTML directly](fetch.md).
For interactive pages, measure the entire action you need. A quick initial
render tells you little about how long it takes to submit a form and see a result.

## What we measured

In a [local Linux ARM64 comparison](../../examples/browser-poc/browser-comparison.md),
we ran three engines on the same host. Each created a task, completed it and
reopened it in 13 TodoMVC implementations. Each engine started from a warm
JVM adapter and launched a fresh browser or worker per render.

The table shows the range across seven runs, with 390 TodoMVC workflows per
engine per run. **Median** is the middle time. **p95** is the time by which
95% of attempts finished. Lower is faster.

| Engine | Median | p95 |
| --- | ---: | ---: |
| domBrowser | 156–167 ms | 1,162–1,186 ms |
| Chromium Headless Shell via CDP | 174–178 ms | 333–346 ms |
| Blood Browser via CDP, preview | 127–129 ms | 249–271 ms |

domBrowser had a lower median than Chromium in every run. Chromium finished
the slowest cases more consistently. Blood was fastest here. Its integration
is a [development preview](../../browser/blood/README.md).

The wider suite included 20 cases and 12,600 measured attempts, including
630 expected misses or timeouts. All met their specified outcomes. These
are **local fixtures on one machine** with pinned builds. Live network delays,
browser reuse and different page APIs can change the ranking.

[Raw measurements](../../examples/browser-poc/browser-comparison-runs.csv) · [Results by case](../../examples/browser-poc/browser-comparison.csv) · [Environment and reproduction](../../examples/browser-poc/browser-comparison.md)

## Choose for your workload

1. Save a representative page and define the expected fields, match counts and final state.
2. Measure the same operation with each [suitable engine](browser.md). Verify the result before counting a run as successful.
3. Separate startup from repeated calls. Track errors and p95 alongside the median.
4. For many queries on one page, [keep the page open](../cli/sessions.md) or save its HTML once and test the rules offline.

If the page depends on layout or graphics, [use Chromium](browser.md#when-to-use-chromium).
For supported DOM actions, [domBrowser](../../browser/dom/README.md) lets you ship a local worker without a separate browser install.
