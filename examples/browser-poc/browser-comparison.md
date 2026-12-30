# Repeating the Linux ARM64 browser comparison

[Issue #453](https://github.com/skrapeit/skrape.it/issues/453) · 28–29 December 2026

**All 5,400 measured attempts met their expected outcomes.** The three runs
included 5,130 positive checks, 90 expected selector misses in domBrowser and
180 expected CDP timeouts. All 189 first renders and warmup checks also passed.
The CSV counts only unexpected timeouts in its timeout columns.

This comparison starts with the `ready-30` reference. The [earlier experiment](https://github.com/skrapeit/skrape.it/pull/479)
had one jQuery failure before the readiness check was added. A separate run
without container init hit the task limit. Both used different setups and are
kept separate from these results.

Each run rotated three engines over 20 cases for 30 rounds. Every engine ran first
ten times per case. The [case table](browser-comparison.csv) lists 30 attempts per
engine and case in each run, including the negative control. Startup, first render
and warmup were recorded separately. Each warm adapter JVM launched a fresh
browser or worker for every render.

## TodoMVC timings

Each cell gives p50 / p95 in milliseconds over the successful create, complete and
reopen workflows across all 13 apps, with 390 attempts per engine and run.
The reference (`ready`) ran on 28 December. Repeats A and B ran in successive
fresh containers on 29 December.

| Engine | Reference | Repeat A | Repeat B |
| --- | ---: | ---: | ---: |
| domBrowser | 156.4 / 1162.2 | 166.2 / 1186.3 | 166.6 / 1180.8 |
| Chromium | 177.3 / 333.3 | 176.3 / 341.6 | 177.0 / 345.7 |
| Blood | 129.3 / 248.8 | 127.9 / 267.5 | 127.5 / 268.8 |

## How much a single case varied

For each positive case and percentile, divide the largest of the three run values
by the smallest, subtract one and express the result as a percentage. The table
summarizes the 19 spreads per engine. The missing-selector control is excluded
because the engines handle absence differently. With 30 passing measurements,
nearest rank selects the 15th and 29th observations in ascending order.

| Engine | Median p50 spread | Largest p50 spread | Median p95 spread | Largest p95 spread |
| --- | ---: | --- | ---: | --- |
| domBrowser | 4.3% | 9.1% (`todo-vue`) | 5.5% | 88.8% (`static`) |
| Chromium | 4.3% | 15.7% (`static`) | 7.0% | 19.2% (`todo-react`) |
| Blood | 1.5% | 26.3% (`todo-jquery`) | 4.7% | 29.7% (`script-form`) |

Across the 57 positive engine and case pairs, median spread was 3.7% at p50 and
5.6% at p95. Blood's jQuery median moved from 131.4 to 162.8 to 128.9 ms.
The largest relative p95 spread came from a short operation. domBrowser's
static-page p95 ranged from 8.2 to 15.5 ms. These three runs establish
variability on one host. Performance budgets remain open. CI checks correctness only.

## Repeat this comparison

Use the [original preparation steps](https://github.com/skrapeit/skrape.it/blob/4fd653a112269bd918060430a79fc3b0ebc7aecc/examples/browser-poc/benchmark.md)
at `4fd653a1`. Its code matches `561990d5` and waits for jQuery's readiness marker.
Place the async JVM JAR from `b0615887` and CDP JAR from `aac92baa` in
`/candidate` ahead of the original bundle in `/bundle`. Use browser-fixtures
0.2.0 and TodoMVC `ff43b02e59dfa604386bb382034b2cd07c2bcd8a`.

Use Temurin 21.0.13.1 on Linux ARM64 and Blood Browser 0.1.12. We ran each
repeat in the ARM64 image `mcr.microsoft.com/playwright:v1.66.0-noble`
with digest `sha256:34fd38488e4367bb217f88795119f8f07eb2822ee8684d7f24d3430945319bbe`
and image ID `sha256:aa1ee4de01ddf60991cff020fa971382154331b99d184a3f05189830f3d4f4b2`.
Use a fresh output directory and container for each run, with
`--init --network=none --cpus=4 --memory=3g --pids-limit=512`.

The following launcher runs Chromium Headless Shell 160.0.8195.19 with its
sandbox disabled. It relies on container isolation. Use it only with these
fixed loopback fixtures, never with untrusted pages.

```sh
#!/bin/sh
exec /ms-playwright/chromium_headless_shell-1259/chrome-headless-shell-linux-arm64/chrome-headless-shell --no-sandbox "$@"
```

Mount the ARM64 Temurin JRE at `/java`, the pinned archive at `/todomvc.zip`
and the launcher, verified Blood binary and `libatomic.so.1` under `/tools`.
Use read-only inputs and a non-root user with write access to `/results` and
an executable 768 MiB tmpfs at `/tmp`. Run this inside the offline container.

```sh
export JAVA_HOME=/java LD_LIBRARY_PATH=/tools HOME=/tmp
export PATH="$JAVA_HOME/bin:$PATH"
export SKRAPE_CHROMIUM=/tools/chrome SKRAPE_BLOOD=/tools/blood-browser
export SKRAPE_REVISION='561990d5 + async b0615887 + CDP aac92baa'
export SKRAPE_CHROMIUM_VERSION='Chrome Headless Shell 160.0.8195.19 (container sandbox only)'
export SKRAPE_BLOOD_VERSION=0.1.12
java -cp '/candidate/*:/bundle/*' it.skrape.browserpoc.BenchmarkKt \
  measure /results/results.json /todomvc.zip 30
```

All recorded host fields except start time matched across the three runs.
The Chromium hash identifies the launcher. The case table includes median sampled
process-tree CPU in milliseconds, peak summed RSS in KiB and peak thread count
over all attempts.
Of 116,011 measured process samples, 1,946 were flagged as incomplete.
Short-lived processes can escape sampling, and shared pages can count more
than once. Host quotas leave room for differences in scheduling.
