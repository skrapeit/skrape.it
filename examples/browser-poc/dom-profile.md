# Measure DOM work and check the extracted value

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
  observed `VmHWM` of any one native worker. It excludes the reused JVM.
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
