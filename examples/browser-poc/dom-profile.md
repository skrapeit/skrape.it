# Measure DOM work and check the extracted value

## Linux ARM64 results

On 29 December 2026, [revision f853f1a0](https://github.com/skrapeit/skrape.it/commit/f853f1a0c6a81803368e067b44a871f778ee4383)
passed seven ordinary smoke checks, one first render, 22 warmups and
**220 of 220 measured attempts**. These included ten expected selector
misses. The [case table](dom-profile.csv) covers the 20 baseline cases,
two offer variants and both negative controls. Blank percentile cells
indicate no completed, correct profile.

| Offer variant | Correct price | Requests | Response bytes | Render p50 / p95 (ms) |
| --- | ---: | ---: | ---: | ---: |
| Load all assets | 10/10 | 5 | 65,964 | 205.436 / 250.465 |
| Skip badge script and theme | 10/10 | 3 | 345 | 106.653 / 154.446 |
| Skip price stylesheet | 0/2 | 4 | 65,942 | No correct result |
| Skip price script | 0/2 | 4 | 65,846 | No correct result |

Omitting the two decorative assets saved 65,619 response bytes every time.
The price stayed at `499`. Rendering finished sooner in all ten pairs,
but order mattered. With the full page first, median render times were
200.661 ms for all assets and 151.447 ms for the smaller load. With the
smaller load first, those medians were 242.436 ms and 99.801 ms respectively.
At ten observations, the nearest-rank p95 is the maximum. These figures
describe one padded local fixture on one host.

All four negative controls returned `pending` with zero reported script
errors. The separate control command failed as intended. Elapsed render
times for the wrong answers were 311.943 and 218.403 ms without the price
stylesheet, and 186.869 and 200.882 ms without the price script. They
are excluded from the percentiles.

Across 130 TodoMVC attempts the median render took 210.262 ms. The
median transport time was 178.675 ms, compared with 1.985 ms for launch
and 30.124 ms for scripting. On the static page, launch took a median
2.878 ms out of a median 9.108 ms render. These stage medians are
independent. They suggest measuring startup separately on small pages
before deciding whether to keep idle workers. The [single-use worker experiment](worker-trial.md)
compares both request latency and the cost of the full process lifecycle.

The Linux sampler reported a child process high water mark for 209 of
220 measured attempts. It caught a child on the static page only once
in ten attempts. Three measured readings exceeded 100 MiB. For example,
the second `script-form` round reported 145,316 KiB for a child and
290,632 KiB for the process tree. The child can still share the JVM's
address space during launch. These readings cannot establish the native
worker's exclusive memory use or a memory saving. Of 4,894 process
samples, 48 were incomplete. Neither the task limit nor the cgroup
memory limit was hit.

## Run the experiment

The measured host used Linux ARM64, Temurin 21.0.13.1+2-LTS, four CPUs,
3 GiB RAM and 512 tasks in a container with init, a read-only root, a
768 MiB executable temporary filesystem and loopback networking only.
The TodoMVC revision was `ff43b02e59dfa604386bb382034b2cd07c2bcd8a`.
The DOM JVM JAR including all three workers had SHA-256
`3ef2eeeda14355629f1f90c23ab40c8666ce0d68293dd1cccc1e83ef01e3fe4a`.

Use the [offline preparation steps](benchmark.md#prepare-once), including
`SKRAPE_REVISION`. The following commands use the bundled JVM renderer,
its standard QuickJS limits and the browser resource policy. No CDP engine
is involved, even when the CDP environment variables are set.

```sh
java -cp "$bundle" "$runner" profile build/profile.json "$archive" 10
java -cp "$bundle" "$runner" profile-loss build/loss.json "$archive" 2
```

The first command must exit successfully. It runs the first render separately,
warms up all 20 comparison fixtures and two offer cases, then measures each
case once per round. Odd rounds visit `offer-all` first and even rounds
visit `offer-skip` first. Both read the same local page. Its price starts at
`pending`. A script writes `499` only when a stylesheet makes the price blue.
The other two resources change a badge. Both have a fixed 32 KiB comment
so a byte difference is easy to reproduce. The price is the assertion.
The badge and the complete HTML can change.

The second command is a separate negative control. It deliberately omits
either the price stylesheet or its script. **Expect a nonzero exit** after
writing the report. Verify every row failed with `Expected price 499, got pending`.
A startup error, script exception or timeout would invalidate the control.
Never mask the exit status of the first command. Both commands keep the
same accuracy checks for every attempt.

## Read the report

- `raw` retains each outcome, including failures. `elapsedMs` covers the case
  and its assertions. `profile.renderMs` measures just the render. The
  [profile fields](../../browser/dom/reference.md#measure-one-render) include
  all navigations during that attempt. Timings are elapsed milliseconds.
  The host can fetch an asset while the worker waits for it.
- Failed renders return no profile. This includes the expected selector
  miss after its checkpoint. A render that finishes with the wrong price
  keeps its raw measurements but fails the check. Only successful outcomes
  contribute to case and profile percentiles in `summary`. Each profile field
  reports the nearest-rank p50 and p95. Read `profileSamples` alongside
  `attempts`. CPU and memory summaries use all available readings, including
  those from failed attempts.
- On Linux, `peakRssKiB` is the maximum sum of simultaneous RSS readings
  for the adapter JVM and its descendants. `childHwmKiB` is the largest
  observed `VmHWM` of any one descendant, including the startup interval
  before the worker executable takes over. The reused JVM's own high
  water mark is excluded. Shared pages can count more than once in RSS.
  Compare `childrenObserved` with `profile.documents` and inspect
  `incompleteSamples`. Sampling every 10 ms can miss a short-lived worker
  or a peak after the last reading. Missing data stays null.
- The [standard execution profile](../../browser/dom/reference.md#execution-profiles)
  keeps one worker per document. Try `EXTENDED` only for a script that needs
  more time or heap. It increases both limits and leaves network checks and
  the navigation deadline in place. The default `SAME_ORIGIN` policy restricts
  external reads. The fixture uses `BROWSER` for stylesheet loading and
  permits only its own loopback origins. Neither raising limits nor relaxing
  URL permissions is needed for an exact resource selection.

Use the original backend or call `withSkippedResources(emptySet())` to
restore loading. Switch from `renderWithProfile` to `render` for normal
requests, or use `measure` for the uninstrumented comparison harness.
Measurements from these modes have different instrumentation costs.
