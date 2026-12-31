# Should domBrowser start workers ahead of a request?

**Defer for 2.0.** The experiment reduced the time a waiting caller saw in
many cases, especially on macOS. Starting a supply, replacing used workers
and disposing of the unused children cost more than that saving in every
measured group. No [M1 performance budget](https://github.com/skrapeit/skrape.it/issues/453)
has been agreed. Keep the existing on-demand renderer and correctness checks.
There is no new runtime option, public API or performance gate.

The [DOM profile](dom-profile.md) found a 2.878 ms median launch in a
9.108 ms static render. Transport dominated its TodoMVC cases. This test
isolates the startup question with an in-memory transport. It cannot
predict savings for live sites or long-lived services.

## What was measured

[Source revision](https://github.com/skrapeit/skrape.it/commit/9e0335088d0c5ef2a83b41131114c521659f7703)
on 29 December 2026. Each run used a new JVM. Three runs used Linux ARM64,
Temurin 21.0.13.1+2-LTS, four CPUs, 3 GiB of RAM and 512 tasks. One separate
run used macOS 27.2.1 on Apple Silicon with JDK 25+37. Keep the hosts separate.

| Arm | When a fresh worker starts |
| --- | --- |
| `DEFAULT` | The shipped `BundledRenderer` starts a process per document. |
| `COLD` | A slot starts a profiled single-use worker on demand. |
| `READY` | Each slot starts a profiled worker ahead of demand and refills after disposal. |

For a like-for-like comparison use `COLD` and `READY`. Both run through
the [same test harness](../../browser/dom/src/jvmTest/kotlin/it/skrape/browser/dom/WorkerTrial.kt)
and [profile handshake](../../browser/dom/worker/README.md). `DEFAULT`
shows the current path without profiling or the test harness's slot logic.
It has no per-worker measurements. To disable prestarting in the experiment
use `withWorkerTrial(prestart = false, ...)`. Production always starts on demand.

Only an isolated process waiting for its first URL can be ready. No worker
ever handles a second document. The slot limit includes starting, idle and
active children. Refilling waits for the previous child to exit. If a render
fails or is cancelled, the experiment discards the child without retrying
the request. The caller retains its context and resource policies. The group
has a five-second readiness timeout. No reuse experiment was attempted.

## Results

All **10,800 measured requests** produced the correct price without a script
error or unexpected resource. All 360 warmup requests passed separately.
The 2,880 measured bursts left zero children after cleanup. No sample
exceeded the configured slot count.

| Host and case | Arm | Request p50 / p95 (ms) | Active requests/s | Full cycle requests/s |
| --- | --- | ---: | ---: | ---: |
| Linux run 1, static, 1 slot, 1 request | DEFAULT | 1.635 / 1.883 | 608 | 576 |
| | COLD | 1.670 / 2.028 | 574 | 535 |
| | READY | 1.001 / 1.363 | 941 | 338 |
| Linux run 1, script, 2 slots, 8 requests | DEFAULT | 8.593 / 13.307 | 639 | 632 |
| | COLD | 8.062 / 13.273 | 620 | 611 |
| | READY | 8.095 / 12.869 | 659 | 561 |
| macOS, static, 1 slot, 1 request | DEFAULT | 12.101 / 12.906 | 82 | 78 |
| | COLD | 12.209 / 14.135 | 81 | 77 |
| | READY | 1.138 / 1.760 | 824 | 40 |
| macOS, script, 2 slots, 8 requests | DEFAULT | 31.325 / 59.017 | 138 | 137 |
| | COLD | 30.394 / 58.733 | 138 | 136 |
| | READY | 18.615 / 46.752 | 173 | 113 |

See [all Linux runs](worker-trial-linux.csv) and [the macOS run](worker-trial-macos.csv).
A group is one combination of host run, page, slot count and burst size.
Compared with `COLD`, `READY` reduced request p50 in 21 of 24 Linux groups
and all eight macOS groups. Active throughput improved in all 32 groups.
Full cycle throughput fell in all 32 against both alternatives.

For example, on Linux run 1 the eight scripted requests waited a median
4.941 ms for a slot in `COLD` and 4.271 ms in `READY`. Median launch time
was 0.718 and 0.720 ms respectively. On macOS the same queue medians were
14.901 and 2.849 ms, while launch took 11.905 and 11.885 ms. Starting the
worker earlier moved some waiting out of the request.

An idle supply used one or two child processes. Linux median summed child
RSS ranged from 3,792 to 3,800 KiB with one slot and from 7,588 to 7,592 KiB
with two. Of 3,751 active process samples, 572 lacked a complete RSS reading.
macOS reported process counts only. Children can exit between samples or
still share memory with the JVM during startup. Summed RSS can double count
shared pages. Sampled peaks can miss short-lived processes.

Each trial deliberately ends after a short burst and pays for one final
unused refill per slot. A long-running service might amortize the initial
and final supplies differently. Revisit only with representative arrival
patterns, agreed latency and idle-memory budgets, and the same isolation tests.

## Reproduce

Follow the [worker build instructions](benchmark.md#prepare-once) on Apple
Silicon. The harness lives entirely in the JVM test source set. Build the
standalone directory and copy it to a supported host with Java 17 or newer.
Run on an idle host without other JVM children. Each invocation requires
a new output directory.

```sh
./gradlew -p browser/dom/worker bundleWorkers
./gradlew :browser:dom:jvmTest -PdomTests=true --tests '*Prestart*' \
  --tests '*WorkerTrialTest' --tests '*TrialMemoryTest'
./gradlew :browser:dom:bundleWorkerTrial
bundle=browser/dom/build/worker-trial
java -cp "$bundle:$bundle/*" it.skrape.browser.dom.WorkerBenchmarkKt 30 run-a
./gradlew -q -p tools/automation workerTrial --args='30 run-a' > summary.csv
```

For the Linux measurements, mount the bundle and JRE read-only in a fresh
ARM64 container. Use `--init --network=none --cpus=4 --memory=3g --pids-limit=512`
with a read-only root, an executable 768 MiB tmpfs at `/tmp`, no added
capabilities and a writable results mount. The worker SHA-256 was
`8eef84e48ba5910e31be392b01d6278bb2659f023172f69b3384cd7c22c12837`.
Summarize on the build host with JDK 25. Pass directories in run order using `--args='30 run-a run-b run-c'`.

## Reading the CSVs

Each run starts with a retained warmup round. Each of the next 30 rounds
covers a static page and an inline script, each with one and two slots,
each at one or four requests per slot. Requests arrive together. All six
arm permutations occur five times per case. A wrong price, error, timeout,
incorrect idle count or leftover child fails the run. The summary rejects
incomplete runs. Use fresh output directories after a failure.

- `requests.csv` measures completion from the start of setting up the
  shared gate through response validation, including scheduling and queueing.
- `workers.csv` covers the children that handled a document in `COLD` and
  `READY`. Queue time ends at slot acquisition. Readiness wait follows it.
  Launch covers process start through the handshake. Idle time counts only
  the interval ready before acquisition. Group by round, page, width, jobs
  and arm. The two files can list requests in different orders.
- `bursts.csv` measures setup through initial readiness, active work through
  the last validated response, and remaining refill wait after sampling stops.
  Total time includes setup, memory probes, the unused final refill and
  teardown. Throughput divides the number of correct requests by summed
  active or total seconds. Percentiles use nearest rank. There is one idle
  memory snapshot before the burst and active sampling at roughly 5 ms
  intervals. Missing memory values stay blank.

The [isolation tests](../../browser/dom/src/jvmTest/kotlin/it/skrape/browser/dom/PrestartIsolationTest.kt)
cover repeated navigation, cookies, storage, globals, timers and policy changes.
The [lifecycle tests](../../browser/dom/src/jvmTest/kotlin/it/skrape/browser/dom/PrestartLifecycleTest.kt)
cover stalls, crashes, cancellation, concurrent request contexts and child cleanup.
