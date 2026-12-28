# M5 · Offline browser replay

[Library roadmap](README.md) · [Milestone on GitHub](https://github.com/skrapeit/skrape.it/milestone/13) · [Tracking issue #451](https://github.com/skrapeit/skrape.it/issues/451)

Turn a failing JavaScript page into a small, deliberately recorded regression test. Make incomplete
recordings visible to the caller.

**Completion criteria**

With the original server stopped and outbound traffic disabled, a fresh isolated worker reproduces the
example or reports a precise mismatch. Exported fixtures pass a privacy review.

**Scope**

2 work items, 10–18 estimated engineering days. Each item includes its tests and documentation.

[DomTrace](../../browser/dom/src/commonMain/kotlin/it/skrape/browser/dom/DomTrace.kt) · [DOM resource policies](../../browser/dom/reference.md#browser-resource-policy) · [CLI evidence #413](https://github.com/skrapeit/skrape.it/issues/413)

## B17 Record bounded GET fixtures at the domBrowser transport boundary

[#468](https://github.com/skrapeit/skrape.it/issues/468) · P2 · 5–9 days · Can start independently · Unblocks [B18](replay.md#b18-replay-a-recorded-javascript-page-with-external-networking-disabled)

A page loads a document, a module and a JSON response. A developer needs to reproduce that sequence later
without storing a complete authenticated browser profile.

**Acceptance criteria**

- [ ] Define a versioned opt-in recording for supported GET requests. Capture request order, identity,
      redirects, status, relevant repeated headers, MIME type and exact response bytes where available.
      Mark omissions and unsupported encodings explicitly.
- [ ] Reuse the one-hop transport and respect resource limits. Record repeated URLs separately. Keep
      ordinary DomTrace behavior unchanged. Exclude credentials and unapproved bodies, and require
      explicit approval for retained content.
- [ ] Test secrets in URLs, headers and bodies, denied resources, truncation, duplicate requests and
      cancellation. Verify that recording adds no requests and produces an inspectable manifest with
      integrity metadata.
- [ ] Document retention, deletion and redaction. Coordinate identifiers and provenance with
      [#413](https://github.com/skrapeit/skrape.it/issues/413) while keeping CLI snapshot replay inert.

## B18 Replay a recorded JavaScript page with external networking disabled

[#469](https://github.com/skrapeit/skrape.it/issues/469) · P2 · 5–9 days · Requires [B17](replay.md#b17-record-bounded-get-fixtures-at-the-dombrowser-transport-boundary) · Unblocks [B22](scale-and-output.md#b22-publish-the-verified-browser-and-extraction-support-matrix)

A test should distinguish a changed extraction rule from an unavailable script. Give the worker only the
approved recorded responses.

**Acceptance criteria**

- [ ] Match ordered requests against the recording. Fail closed on missing, incompatible, ambiguous,
      altered or redacted input. No live fallback, writes, stored user session or widening of URL policy.
- [ ] Stop the source server and disable egress. Run a trusted fixture with a redirect, module, repeated
      fetch and delayed value in a fresh isolated worker. Confirm the selected fields, exact request
      count and a deliberate negative case.
- [ ] Document the difference between executing recorded scripts and reading an inert snapshot. Cover
      clock and storage limits, cleanup, unsupported service workers and versions. Provide a CI
      regression example shared with [#429](https://github.com/skrapeit/skrape.it/issues/429).
