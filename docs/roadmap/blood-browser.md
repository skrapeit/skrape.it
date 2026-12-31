# M2 · CDP and Blood Browser preview

[Library roadmap](README.md) · [Milestone on GitHub](https://github.com/skrapeit/skrape.it/milestone/10) · [Tracking issue #451](https://github.com/skrapeit/skrape.it/issues/451)

Choose a verified Blood Browser executable on the JVM and keep the same Kotlin extractor. Continue to
support Chromium through the existing adapter.

**Completion criteria**

A staged consumer runs a full form flow on each advertised host, including a clean install and an offline
run. Publish limitations, test results and a way to return to the previous backend.

**Scope**

3 work items, 12–21 estimated engineering days. Each item includes its tests and documentation.

[Direct CDP](../../browser/cdp/README.md) · [Lightpanda provisioning](../../browser/lightpanda/README.md) · [Blood CDP](https://github.com/context-dot-dev/blood-browser/blob/v0.1.12/docs/CDP.md) · [Upstream security guidance](https://github.com/context-dot-dev/blood-browser/blob/v0.1.12/SECURITY.md)

## B03 Find and click targets inside open shadow roots over CDP

[#454](https://github.com/skrapeit/skrape.it/issues/454) · P1 · 3–5 days · Can start independently · Unblocks [B04](blood-browser.md#b04-qualify-a-supplied-blood-browser-executable-against-the-cdp-contract)

A selector can match the visible input in Lit and Web Components while document.querySelector finds
nothing. Use the same search order for waits and interactions.

**Acceptance criteria**

- [ ] Look in the document first and then traverse reachable open roots deterministically. Test nested
      roots, duplicate targets, inaccessible closed roots, missing elements and invalid CSS.
- [ ] Verify hit testing through shadow hosts with a covered control, a clickable host and a moving
      target. Bound repeated scans by the render deadline and preserve light DOM serialization.
- [ ] Run the seven browser scenarios and all 13 TodoMVC apps with Chromium. Recheck Lit and Web
      Components with a supplied Blood executable. Keep evidence for both browsers, including any
      unsupported behavior.

## B04 Qualify a supplied Blood Browser executable against the CDP contract

[#455](https://github.com/skrapeit/skrape.it/issues/455) · P1 · 4–7 days · Requires [B02](reliability.md#b02-compare-browser-correctness-and-cost-on-repeatable-local-pages), [B03](blood-browser.md#b03-find-and-click-targets-inside-open-shadow-roots-over-cdp) · Unblocks [B05](blood-browser.md#b05-ship-an-optional-blood-browser-adapter-for-the-jvm)

A developer with a locally provisioned Blood binary should be able to test one extractor without changing
the engine used by other jobs. Start with the known 0.1.12 comparison and review the current release
separately.

**Acceptance criteria**

- [ ] Add a named opt-in Blood run using the private debugging pipe. Share the CDP implementation, give
      engines distinct names in diagnostics and keep the existing Chromium constructor and defaults
      working. Report supported operations conservatively.
- [ ] Check final URL, status, repeated cookies, history changes, action timing, process cleanup, proxy
      routing and origin-scoped headers. Reproduce the Playwright interception failure with test
      credentials and record the affected combination separately.
- [ ] Run versioned fixtures on Linux ARM64 first and test Linux x64 and macOS ARM64 before advertising
      them. Document platform prerequisites, unsupported capabilities, limitations of upstream worker
      isolation and the policy for testing untrusted pages.
- [ ] Verify a caller-supplied path offline. No runtime download, exposed control port, silent engine
      switch or dependency on Playwright in the direct CDP path.

## B05 Ship an optional Blood Browser adapter for the JVM

[#456](https://github.com/skrapeit/skrape.it/issues/456) · P1 · 5–9 days · Requires [B04](blood-browser.md#b04-qualify-a-supplied-blood-browser-executable-against-the-cdp-contract) · Unblocks [B22](scale-and-output.md#b22-publish-the-verified-browser-and-extraction-support-matrix)

Make the qualified runtime convenient to install on supported hosts. Keep the executable override for
pinned and offline deployments.

**Acceptance criteria**

- [ ] Review the proposed `skrapeit-browser-blood` artifact and `BloodBrowserBackend` entry point with
      staged Gradle and Maven consumers. Delegate browser control to the qualified CDP code. Keep the
      binary out of the core and domBrowser dependency graphs.
- [ ] Pin versions, digests and notices per supported target. Support `prepare()`, a verified local cache
      and a supplied executable. Document automatic installation on first use of the managed mode and
      give installation a separate deadline.
- [ ] Test a clean host, corrupt archive, interrupted and concurrent installation, unsupported
      architecture, empty offline cache and successful offline reuse. Never launch an unverified managed
      executable.
- [ ] Publish the verified host and action matrix, a working example, upgrade and rollback steps. Keep
      the preview opt-in. Cloud adoption needs a separate isolation and egress review.
