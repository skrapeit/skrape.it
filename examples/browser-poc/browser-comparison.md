# Repeating the Linux ARM64 browser comparison

[Issue #453](https://github.com/skrapeit/skrape.it/issues/453) · 28–30 December 2026

**All 12,600 measured attempts met their expected outcomes.** Repeats E and F
added 3,600 attempts. Across seven runs, 11,970 positive checks passed. The
missing-selector control gave 210 expected misses in domBrowser and 420
expected CDP timeouts. All 21 first renders and 420 warmups also met their
expected outcomes. The case table's timeout columns and the run table's
`timeouts` count only unexpected timeouts. The run table lists the control
separately under `expectedMisses` and `expectedTimeouts`.

This comparison starts with the `ready-30` reference. The [earlier experiment](https://github.com/skrapeit/skrape.it/pull/479)
had one jQuery failure before the readiness check was added. A separate run
without container init hit the task limit. Both used different setups and are
kept separate from these results.

Each run rotated three engines over 20 cases for 30 rounds. Every engine ran
first ten times per case. The [case table](browser-comparison.csv) lists 30
attempts per engine and case in each run, including the negative control.
The [run table](browser-comparison-runs.csv) separates adapter JVM startup,
first static render, warmups and measured attempts. Each row includes the UTC
start time and SHA-256 of the corresponding JSON report. Each warm adapter
JVM launched a fresh browser or worker for every render.

## TodoMVC timings

Each cell gives p50 / p95 in milliseconds over all 390 create, complete and
reopen workflows across the 13 apps for one engine and run. The reference
(`ready`) ran on 28 December. Repeats A through D ran on 29 December.
E and F followed on 30 December. Each repeat ran in a fresh container on the
same host.

| Engine | Reference | Repeat A | Repeat B | Repeat C | Repeat D | Repeat E | Repeat F |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| domBrowser | 156.4 / 1162.2 | 166.2 / 1186.3 | 166.6 / 1180.8 | 167.3 / 1183.1 | 166.1 / 1182.9 | 165.1 / 1183.5 | 160.9 / 1163.7 |
| Chromium | 177.3 / 333.3 | 176.3 / 341.6 | 177.0 / 345.7 | 176.4 / 338.5 | 176.2 / 343.8 | 178.3 / 341.5 | 174.0 / 335.5 |
| Blood | 129.3 / 248.8 | 127.9 / 267.5 | 127.5 / 268.8 | 128.2 / 271.1 | 128.6 / 271.4 | 128.5 / 269.7 | 128.0 / 265.5 |

## How much a single case varied

For each positive case and percentile, divide the largest of the seven run values
by the smallest, subtract one and express the result as a percentage. The table
summarizes the 19 spreads per engine. The missing-selector control is excluded
because the engines handle absence differently. With 30 passing measurements,
nearest rank selects the 15th and 29th observations in ascending order.

| Engine | Median p50 spread | Largest p50 spread | Median p95 spread | Largest p95 spread |
| --- | ---: | --- | ---: | --- |
| domBrowser | 5.5% | 15.7% (`static`) | 5.7% | 88.8% (`static`) |
| Chromium | 6.3% | 22.8% (`todo-vue`) | 8.3% | 19.2% (`todo-react`) |
| Blood | 3.3% | 26.5% (`todo-jquery`) | 6.2% | 29.7% (`script-form`) |

Across the 57 positive engine and case pairs, median spread was 5.2% at p50 and
6.9% at p95. Blood's jQuery medians were 131.4, 162.8, 128.9, 159.8, 161.7, 156.8
and 128.7 ms in run order. On the short static fixture, domBrowser's p95 ranged
from 8.2 to 15.5 ms. The largest absolute p95 difference was
40.3 ms for domBrowser on `todo-emberjs`.

### What changed on the third day

Compare E and F with the [first five runs](https://github.com/skrapeit/skrape.it/pull/524).
The p50 range widened for 25 of the 57 positive pairs and the p95 range
widened for 15. A wider range can mean a faster minimum, a slower
maximum or both. The counts below exclude the missing-selector control.

| Percentile | Lower minimum | Higher maximum | Both new runs above the previous maximum |
| --- | ---: | ---: | ---: |
| p50 | 18 | 12 | 0 |
| p95 | 6 | 10 | 1 |

A pair can have both a lower minimum and a higher maximum. Only Blood on
`todo-preact` exceeded the previous p95 maximum in both new runs. Its p95
rose from a previous high of 137.1 ms to 137.7 ms in E and 138.9 ms in F.

All seven runs used the same code on one host over three days. These changes
alone cannot establish a regression. The [timing budgets](benchmark.md#check-the-linux-arm64-timing-budgets)
use all seven runs as a fixed reference for this host. They require two
consecutive increases above the same limit. CI checks correctness only.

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

All recorded host fields except start time matched across the seven runs.
The Chromium hash in each JSON report identifies the launcher. The six repeat
runs also recorded matching hashes for the underlying shell. The case table
includes median sampled process-tree CPU in milliseconds, peak summed RSS in
KiB and peak thread count over all attempts.
Of 270,555 measured process samples, 4,727 were flagged as incomplete.
Short-lived processes can escape sampling, and shared pages can count more
than once. Host quotas leave room for differences in scheduling.
