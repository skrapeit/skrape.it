# M6 · Worker efficiency and visual output

[Library roadmap](README.md) · [Milestone on GitHub](https://github.com/skrapeit/skrape.it/milestone/14) · [Tracking issue #451](https://github.com/skrapeit/skrape.it/issues/451)

Spend less time and memory on repeated jobs while keeping documents isolated. Let capable engines produce
a screenshot or PDF from the page the extractor saw.

**Completion criteria**

Publish comparable measurements, a worker strategy decision and an explicit support matrix for optional
outputs. Verify isolation, one render per job and rollback on the supported hosts.

**Scope**

4 work items, 19–38 estimated engineering days. Each item includes its tests and documentation.

[DOM architecture](../../browser/dom/reference.md#how-a-document-runs) · [Engine selection](../2.0/browser.md) · [Published consumers](../../examples/README.md)

## B19 Profile rendering stages and control optional resource loads

[#470](https://github.com/skrapeit/skrape.it/issues/470) · P3 · 4–8 days · Requires [B01](reliability.md#b01-bound-jvm-http-threads-when-request-deadlines-vary), [B02](reliability.md#b02-compare-browser-correctness-and-cost-on-repeatable-local-pages) · Unblocks [B20](scale-and-output.md#b20-evaluate-prestarted-dom-workers-without-weakening-document-isolation)

Find the expensive stages of a job before tuning worker startup. Let users skip work that does not affect
the fields they need.

**Acceptance criteria**

- [ ] Measure transport, worker launch, initialization, parsing, script execution and serialization
      independently. Track body sizes, request counts and high-water memory on the same fixtures as the
      baseline.
- [ ] Review existing DOM execution profiles and URL policies. Provide a bounded opt-in resource filter
      only where it reduces measured work. Preserve mandatory policy checks for redirects, origins and
      credentials.
- [ ] Test a page that needs a stylesheet or script for its result. Publish accuracy and timing changes
      together, including failures and a documented way to return to the existing defaults.

## B20 Evaluate prestarted DOM workers without weakening document isolation

[#471](https://github.com/skrapeit/skrape.it/issues/471) · P3 · 6–12 days · Requires [B19](scale-and-output.md#b19-profile-rendering-stages-and-control-optional-resource-loads) · Unblocks [B22](scale-and-output.md#b22-publish-the-verified-browser-and-extraction-support-matrix)

A caller rendering many small documents spends time on startup. Compare a bounded supply of fresh workers
with the current process-per-document model.

**Acceptance criteria**

- [ ] Compare cold, prestarted single-use and any explicitly isolated reuse experiment at equal
      concurrency. Account for idle processes, memory, startup cost, queue delay and throughput. Keep the
      current mode available.
- [ ] Exercise cookies, storage, globals, outstanding timers, process crashes, hangs, cancellation and
      repeated navigation. A later document must never observe earlier state. Do not reuse a failed or
      uncertain worker.
- [ ] Record a ship or defer decision against the M1 budgets. Promote only a measured improvement that
      preserves host controls and isolation. Include a way to turn the optimization off and a test for
      child cleanup.

## B21 Capture a screenshot or PDF alongside the selected HTML

[#472](https://github.com/skrapeit/skrape.it/issues/472) · P3 · 6–12 days · Requires [B11](interactions.md#b11-define-compatible-capability-checks-for-new-browser-operations) · Unblocks [B22](scale-and-output.md#b22-publish-the-verified-browser-and-extraction-support-matrix)

A user wants the invoice data and a visual record of the same interaction. Keep binary output optional
and choose a backend that can generate it.

**Acceptance criteria**

- [ ] Define opt-in PNG and PDF capture for a tested browser. Specify viewport, page or element scope,
      supported formats, timing, maximum bytes and behavior on partial failure. Start with Chromium and
      qualify Blood separately.
- [ ] Read a unique page marker from the HTML and verify it in the associated artifact. Use a request
      counter to prove one navigation and one action sequence. Test oversized pages, cancellation and
      unsupported outputs.
- [ ] Keep binary dependencies out of the parser and the ordinary HTML path. Document output ownership,
      sensitive content and deletion. Keep storage and network delivery under caller control.

## B22 Publish the verified browser and extraction support matrix

[#473](https://github.com/skrapeit/skrape.it/issues/473) · P3 · 3–6 days · Requires [B05](blood-browser.md#b05-ship-an-optional-blood-browser-adapter-for-the-jvm), [B07](page-data.md#b07-expose-json-ld-blocks-and-optional-typed-decoding), [B08](page-data.md#b08-extract-html-tables-as-stable-rows-with-named-columns), [B10](page-data.md#b10-identify-the-main-article-and-explain-ambiguous-selections), [B13](interactions.md#b13-read-a-bounded-javascript-result-from-the-live-page), [B14](interactions.md#b14-select-options-toggle-controls-scroll-and-hover-with-explicit-semantics), [B15](interactions.md#b15-wait-for-the-intended-navigation-or-response-without-missing-fast-events), [B16](interactions.md#b16-support-controlled-uploads-and-downloads-on-capable-backends), [B18](replay.md#b18-replay-a-recorded-javascript-page-with-external-networking-disabled), [B20](scale-and-output.md#b20-evaluate-prestarted-dom-workers-without-weakening-document-isolation), [B21](scale-and-output.md#b21-capture-a-screenshot-or-pdf-alongside-the-selected-html)

A Kotlin user should be able to choose the smallest supported dependency for a particular job and know
what happens if a required capability is missing.

The [working support matrix](../2.0/browser-support.md) links each choice to its host checks,
known limitations and a fallback the caller can select before rendering.

**Acceptance criteria**

- [ ] Consolidate host, version, action, navigation, output, resource and isolation evidence with known
      failures. Give each experimental combination a supported, preview or deferred status and a fallback
      chosen by the caller.
- [ ] Verify a staged consumer that reads a saved offer, changes a variant in a browser and rechecks the
      result offline. Add a non-commerce example for a timetable or article. Confirm no duplicate
      requests or hidden engine changes.
- [ ] Rehearse upgrade and rollback. Review ABI, source compatibility, worker and Remote protocols,
      packaging, documentation and migration from earlier releases. Record remaining limitations and link
      the evidence for each decision.
- [ ] Let each complete milestone ship independently. The final review covers the whole roadmap and does
      not hold earlier improvements for a simultaneous release.
