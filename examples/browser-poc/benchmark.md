# Offline browser comparison

Use `smoke` to check a change before timing it. Use `measure` to collect repeated observations on
a controlled host. The optional `blood` mode runs the same checks once against a supplied Blood
Browser executable through its private CDP pipe.

Use [`profile`](dom-profile.md) to measure separate DOM stages, body sizes and
worker memory on the same fixtures. Its resource controls also check whether
the extracted value survives skipping an individual asset.

## Prepare once

Build the [bundled workers](../../CONTRIBUTE.md#install-project-into-local-maven-repository) on
Apple Silicon using JDK 25, Xcode, Node and npm. The Gradle tasks resolve the dependencies and
verify the TodoMVC archive. They are the online preparation step.

```sh
./gradlew -p browser/dom/worker bundleWorkers
./gradlew -PbrowserPoc=true :browser:dom:prepareTodoMvc \
  :examples:browser-poc:jvmTest :examples:browser-poc:bundleCdp
export SKRAPE_REVISION="$(git rev-parse HEAD)"
bundle='examples/browser-poc/build/bundle-cdp/*'
archive=browser/dom/build/todomvc/ff43b02e59dfa604386bb382034b2cd07c2bcd8a.zip
runner=it.skrape.browserpoc.BenchmarkKt
```

Copy the bundle and ZIP to a supported host with Java 17 or newer. Preserve the revision label
and paths or adjust the variables. Use a fresh machine or container with loopback available,
outbound networking disabled and fixed CPU, memory and task limits. Linux with readable procfs
and cgroup v2 gives the most complete measurements. The harness launches only the configured
binaries. It does not configure a firewall or provision a browser.

For Docker, use [`docker run --init`](https://docs.docker.com/engine/containers/multi-service_container/)
so the container reaps orphaned browser processes. Without an init process, repeated Chromium
launches can exhaust the task limit. If failures cluster late in a run, check `pids.events` in
the container's cgroup and keep the affected observations separate from a fresh run.

## Check correctness

```sh
java -cp "$bundle" "$runner" smoke build/dom-smoke.json
export SKRAPE_CHROMIUM=/absolute/path/to/chrome-headless-shell
export SKRAPE_CHROMIUM_VERSION="$("$SKRAPE_CHROMIUM" --version)"
java -cp "$bundle" "$runner" smoke build/browser-smoke.json
```

The seven cases check a static heading, final URL and HTTP 418 with two distinct cookie headers,
a script-edited form navigation, a delayed module and fetch, submission by click, submission by
Enter and a missing selector. The last case must reach a loopback checkpoint from page script
before the selector miss counts. domBrowser drains virtual timers and reports a missing target.
CDP waits for the deadline. The report distinguishes these outcomes from startup and navigation
timeouts. Pull requests run these cases with domBrowser and Chromium on the macOS staging runner.

## Qualify Blood Browser

Use the prepared bundle and ZIP on an isolated host. Supply a trusted binary and set its
actual version. Keep `SKRAPE_REVISION` from the build. For the 0.1.12 comparison, run

```sh
export SKRAPE_BLOOD=/absolute/path/to/blood-browser
export SKRAPE_BLOOD_VERSION=0.1.12
java -cp "$bundle" "$runner" blood build/blood.json "$archive"
```

This command runs only Blood, even when `SKRAPE_CHROMIUM` is set. It checks all seven smoke
cases and 13 TodoMVC workflows once, with phase `qualification`. The report records your
version label and the executable's SHA-256. Supply a readable, executable file.
A missing path or version stops the command.
A worker that cannot start produces unavailable rows. Any failed case causes a nonzero exit.
Use the [direct CDP tests](../../browser/cdp/README.md) for separate checks of process cleanup,
proxy routing and origin-scoped headers.

## Measure whole workflows

For a three-engine comparison also set `SKRAPE_BLOOD` and `SKRAPE_BLOOD_VERSION` to the executable
path and version. Leave both unset for the standard two-engine comparison. The full run requires
Chromium, a revision label, external engine versions and the pinned ZIP.

```sh
java -cp "$bundle" "$runner" measure build/browser-measured.json "$archive" 6
```

The final argument sets the number of measured rounds (1–100). A multiple of the engine count
balances first position. Each round includes the smoke set and all 13 TodoMVC apps. In jQuery,
the input exists before the application registers its Enter handler. Every engine waits for the
fixture's `#appIsReady` marker before typing. This wait counts toward the deadline. At creation,
completion and reopening, each app must show exactly one named task with the right checkbox state
and remaining count. The check polls the live document and reachable open shadow roots. Each
successful transition leaves its own marker for final snapshot verification. A stale counter,
a missing input or an incorrect title alone cannot satisfy that check.

The fixture server serves the same files for each engine. Tests use same-origin GET requests.
domBrowser uses its browser resource policy and restricts navigation to the test origins. CDP uses
the browser's normal resource loader. Rendering, CSS, image loading and timer behavior differ
between engines. The comparison measures a verified user workflow, including browser startup,
transport and final parsing. It cannot isolate JavaScript execution speed.

## Read the JSON

- `host` records versions, artifact hashes, time, OS, limits, fixture revision and omissions.
  The reported JVM heap limit and processor count belong to the coordinator. Set common JVM
  options through `JAVA_TOOL_OPTIONS` when you need the same settings for each fork.
  A launcher script's hash identifies the launcher. Record the actual binary version separately.
- `workerStartupMs` measures each dedicated JVM up to its ready signal. `first-render` measures
  its first static page. `warmup` visits every case once. `measured` reuses each adapter JVM
  and rotates engine order by round and case. Every render launches a fresh browser or DOM worker.
- `raw` preserves execution order, deadline, result and diagnostics. `summary` groups by phase,
  engine and case. Latency p50 and p95 use nearest rank over passing samples. A group with zero
  successes has null percentiles. Failures include unexpected timeouts. Expected negative outcomes
  have separate counts. Any failed attempt, including warm-up, causes a nonzero exit after writing
  the report. A worker that cannot start has a null startup time and `unavailable` rows.
  Other engines continue. No action is retried.
- Resource summaries include all attempts with readings, even failed attempts. The coordinator
  samples the adapter JVM and its descendants before and after each request and approximately
  every 10 ms while waiting. CPU is accumulated observed process time. Peak RSS in KiB and
  thread counts are sums across the tree at the same instant. Shared memory may count more
  than once. Processes can exit between samples. `incompleteSamples` flags detected gaps.
  Unavailable metrics are null. The shared fixture server and coordinator run outside the tree.

## Set a baseline

The [Linux ARM64 comparison](browser-comparison.md) shows how p50 and p95 varied
by case across seven 30-round runs of the same benchmark revision. The
[run table](browser-comparison-runs.csv) separates worker startup, first
render, warmups and measured outcomes for each engine.

Repeat the full command with distinct output files on an idle host. Keep binaries, revision,
network policy, JVM settings and cgroup limits fixed. Check every failure before comparing
timings. Keep raw reports for review. Compare the spread of each case's p50 and p95 between
independent runs. Collect enough observations for the tail before proposing a time budget.
A short run with three or six samples reports the maximum as p95.

## Check the Linux ARM64 timing budgets

The [seven runs](browser-comparison.md) from 28–30 December 2026 define the
reference for this host. Compare two consecutive, complete runs of the **same
candidate**. Run the [checker](../../tools/automation/src/main/kotlin/Budgets.kt) from
the repository root after collecting both JSON files.

```sh
FIRST=build/first.json SECOND=build/second.json ./gradlew -p tools/automation browserBudgets
```

1. Follow the [pinned comparison setup](browser-comparison.md#repeat-this-comparison)
   on the same isolated machine. Use the original runner, fixtures and browser
   binaries. Run all three engines for 30 rounds. Label the candidate with
   `SKRAPE_REVISION`. Keep its DOM, CDP and async JARs identical between runs.
2. Use a fresh container for each run. Keep both reports and the browser exit
   codes, even on failure. Never skip an intervening run. After an interruption,
   investigate it and start a new pair.
3. Check the image, underlying Chromium binary, CPU and network isolation
   independently. The [recorded host fields](browser-comparison-host.json)
   include the launcher hash. They cannot establish machine identity, the
   shell binary behind the launcher or whether you omitted a run.

The checker validates the raw outcomes and recomputes percentiles before
comparing times. It rejects invalid, incomplete or incompatible reports.
For each of 57 engine and case pairs, take the median of the seven p50
values and separately of the seven p95 values in the [case table](browser-comparison.csv).
Use only the reference and repeats A through F, even if later runs are added.

| Metric | Required increase in each run | Result |
| --- | --- | --- |
| p50 | More than 10% **and** more than 5 ms | Warning |
| p95 | More than 20% **and** more than 10 ms | Diagnostic |

Both runs must exceed the limit for the same engine, case and percentile.
For example, domBrowser's static p50 reference is 4.296 ms. Its limit is
9.296 ms because the 5 ms minimum exceeds 10% of the reference. Exactly
9.296 ms does not count. A single spike produces no warning. At 30 samples,
p95 is the second slowest observation, so inspect its raw timings before
drawing conclusions.

Timing signals exit successfully. First renders, warmups and the missing
selector control count toward correctness only. Unexpected results, timeouts
or unavailable workers still fail the run. CPU, memory and thread readings
remain descriptive. CI runs the offline correctness check and tests the
rules on synthetic inputs. It does not time shared runners against this host.

Collect a new baseline before changing the host, runner, external engine,
dispatcher or resource policy. Keep other hosts separate.
