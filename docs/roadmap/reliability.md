# M1 · Reliability and benchmarks

[Library roadmap](README.md) · [Milestone on GitHub](https://github.com/skrapeit/skrape.it/milestone/9) · [Tracking issue #451](https://github.com/skrapeit/skrape.it/issues/451)

Run a long scrape without exhausting the host. Compare engines by the values they return and the
resources they consume.

**Completion criteria**

A repeatable offline run shows bounded thread use under changing deadlines. The report lists failures
alongside timings and identifies the host, fixture revisions and engine versions.

**Scope**

2 work items, 8–14 estimated engineering days. Each item includes its tests and documentation.

[HTTP fetcher](../../fetcher/async/src/okHttpMain/kotlin/it/skrape/fetcher/DefaultFetch.kt) · [Navigation timeouts](../../browser/dom/src/commonMain/kotlin/it/skrape/browser/dom/NavigationSession.kt) · [Browser comparison](../../examples/browser-poc/README.md)

## B01 Bound JVM HTTP threads when request deadlines vary

[#452](https://github.com/skrapeit/skrape.it/issues/452) · P0 · 3–5 days · Can start independently · Unblocks [B19](scale-and-output.md#b19-profile-rendering-stages-and-control-optional-resource-loads)

During a long run the remaining time varies on each resource fetch. A local probe reached the container
task limit even though the pages ran sequentially. Investigate the lifetime of the default HTTP
dispatcher on the current branch.

**Acceptance criteria**

- [ ] Use a loopback server and a counting executor or equivalent test hook. Compare equal timeouts,
      changing timeouts and a page with several external scripts. Show the failing behavior before fixing
      it.
- [ ] Keep executor creation bounded by owned clients and permitted concurrency. Repeat 100 sequential
      renders under a fixed task limit and show that idle thread counts plateau. Record the peak and the
      number of requests.
- [ ] Retest parallel requests, cancellation, proxy isolation, prompt JVM exit and caller-owned clients.
      Count requests to prove that a failed mutation is never repeated by the transport.

## B02 Compare browser correctness and cost on repeatable local pages

[#453](https://github.com/skrapeit/skrape.it/issues/453) · P0 · 5–9 days · Can start independently · Unblocks [B04](blood-browser.md#b04-qualify-a-supplied-blood-browser-executable-against-the-cdp-contract), [B19](scale-and-output.md#b19-profile-rendering-stages-and-control-optional-resource-loads)

A faster snapshot can contain yesterday’s price. Compare the same observable result across domBrowser,
Chromium and optional engines using one reproducible harness.

**Acceptance criteria**

- [ ] Build on examples/browser-poc and the pinned TodoMVC assets. Cover static HTML, redirects, repeated
      headers, delayed modules and fetch, click, Enter, a missing selector and all 13 create, complete
      and reopen flows.
- [ ] Compare matched inputs, resource policies and end conditions. Split startup from warm runs,
      alternate order and report per-case success, timeouts, p50, p95, CPU, peak process-tree memory and
      thread counts. Identify omissions and record sample sizes, versions, machine limits and raw
      results.
- [ ] Run a small offline correctness set in CI. Provide a repeatable full run on a controlled host with
      a machine-readable report. Agree on per-host regression budgets after collecting baseline variance.
      Never hide failed cases in aggregate timings.
