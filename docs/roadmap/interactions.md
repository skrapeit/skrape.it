# M4 · Reliable browser interactions

[Library roadmap](README.md) · [Milestone on GitHub](https://github.com/skrapeit/skrape.it/milestone/12) · [Tracking issue #451](https://github.com/skrapeit/skrape.it/issues/451)

Change a product variant, wait for the corresponding offer and read a computed value without submitting a
form twice.

**Completion criteria**

A delayed offer, a redirect and a cancelled submit all behave as documented. A client can discover
unsupported combinations before running any action. Older Remote consumers keep working.

**Scope**

6 work items, 29–53 estimated engineering days. Each item includes its tests and documentation.

[Browser contracts](../../browser/src/commonMain/kotlin/it/skrape/browser/BrowserBackend.kt) · [Remote](../../browser/remote/README.md) · [CLI action plans #427](https://github.com/skrapeit/skrape.it/issues/427)

## B11 Define compatible capability checks for new browser operations

[#462](https://github.com/skrapeit/skrape.it/issues/462) · P1 · 3–6 days · Can start independently · Unblocks [B12](interactions.md#b12-wait-for-text-counts-attributes-and-visibility-after-a-page-changes), [B13](interactions.md#b13-read-a-bounded-javascript-result-from-the-live-page), [B14](interactions.md#b14-select-options-toggle-controls-scroll-and-hover-with-explicit-semantics), [B15](interactions.md#b15-wait-for-the-intended-navigation-or-response-without-missing-fast-events), [B16](interactions.md#b16-support-controlled-uploads-and-downloads-on-capable-backends), [B21](scale-and-output.md#b21-capture-a-screenshot-or-pdf-alongside-the-selected-html)

[Decision on plan validation and compatibility](../decisions/0009-browser-plans.md)

Existing applications and Remote clients must continue to run their action plans. A new unsupported step
must be rejected before an earlier click can submit a form.

**Acceptance criteria**

- [ ] Review the sealed `BrowserStep` hierarchy, action enums, capability declarations, snapshot
      constructors and worker protocol. Document source and binary compatibility, including exhaustive
      Kotlin `when` expressions and named arguments.
- [ ] Design explicit support for conditions, computed results and optional output. Validate complete
      plans before execution. Cover a legacy backend, unavailable option, unknown remote capability,
      incompatible worker and an older client talking to a newer server.
- [ ] Keep existing Remote v1 payloads working. Select a versioned or negotiated path for new operations,
      return actionable indexed errors without secrets and prove zero side effects for rejected plans.
- [ ] Check common tests, staged consumers and ABI impact before accepting the design. Keep privileged
      JavaScript out of declarative CLI and MCP plans.

## B12 Wait for text, counts, attributes and visibility after a page changes

[#463](https://github.com/skrapeit/skrape.it/issues/463) · P1 · 6–10 days · Requires [B11](interactions.md#b11-define-compatible-capability-checks-for-new-browser-operations) · Unblocks [B15](interactions.md#b15-wait-for-the-intended-navigation-or-response-without-missing-fast-events)

A price element already exists before the user selects a new variant. The scraper must observe the new
value before it returns the page.

**Acceptance criteria**

- [ ] Specify proposed `waitForText`, `waitForCount` and `waitForAttribute` behavior for empty values,
      missing targets, partial matches and invalid selectors. Define visible and hidden states for
      engines that can measure them.
- [ ] Use one request deadline across actions and waits. Respect virtual timers, cancellation and pending
      navigation. Give a bounded diagnostic on timeout without revealing field values. Keep existing CSS
      wait semantics.
- [ ] Repeat a stale-price case and the Backbone and Preact counter changes at least 20 times per
      fixture. Verify exactly one action per intended change and no reads of the previous result.
      Exercise domBrowser, CDP and a Remote round trip where supported.
- [ ] Share the postcondition examples with [CLI #427](https://github.com/skrapeit/skrape.it/issues/427).
      Document any engine-specific differences in visibility or event timing.

## B13 Read a bounded JavaScript result from the live page

[#464](https://github.com/skrapeit/skrape.it/issues/464) · P1 · 5–9 days · Requires [B11](interactions.md#b11-define-compatible-capability-checks-for-new-browser-operations) · Unblocks [B22](scale-and-output.md#b22-publish-the-verified-browser-and-extraction-support-matrix)

A Kotlin scraper needs hydration state from the active document. It should not have to put the value into
an HTML attribute or reload the page.

**Acceptance criteria**

- [ ] Add a distinct opt-in evaluation path for trusted callers. Preserve the existing `javascript`
      action that discards the result. Return a bounded JSON value with the matching snapshot and
      demonstrate optional typed decoding.
- [ ] Distinguish null, undefined, serialization errors, cyclic values, script failures and timeouts.
      Document promise handling, navigation, cancellation, depth and byte limits. Test that reading the
      result twice does not execute the expression twice.
- [ ] Support a trusted predicate wait under the same deadline on capable engines. Keep unsupported
      execution disabled. A Remote service must explicitly allow evaluation. Declarative CLI and MCP
      plans stay free of arbitrary scripts.
- [ ] Use a variant object, an open shadow value and a script with a counted side effect in tests. Verify
      that diagnostics do not leak the expression or result.

## B14 Select options, toggle controls, scroll and hover with explicit semantics

[#465](https://github.com/skrapeit/skrape.it/issues/465) · P2 · 5–9 days · Requires [B11](interactions.md#b11-define-compatible-capability-checks-for-new-browser-operations) · Unblocks [B22](scale-and-output.md#b22-publish-the-verified-browser-and-extraction-support-matrix)

Select a product size, request delivery, reveal a lazy list and open a menu through typed steps.

**Acceptance criteria**

- [ ] Define `select` by value, `check` and `uncheck`, `scrollTo` and `hover` on supported engines.
      Preserve idempotence for controls already in the requested state.
- [ ] Test disabled and missing options, wrong input types, duplicate values, event order, a lazy list
      and a menu that requires real pointer input. Report unsupported behavior before executing the plan.
- [ ] Exercise a staged consumer and document differences between simulated DOM events and native input.
      Reuse the selector and deadline rules of the existing actions.

## B15 Wait for the intended navigation or response without missing fast events

[#466](https://github.com/skrapeit/skrape.it/issues/466) · P2 · 5–9 days · Requires [B11](interactions.md#b11-define-compatible-capability-checks-for-new-browser-operations), [B12](interactions.md#b12-wait-for-text-counts-attributes-and-visibility-after-a-page-changes) · Unblocks [B22](scale-and-output.md#b22-publish-the-verified-browser-and-extraction-support-matrix)

A click can trigger an immediate redirect, a same-document route or a background request. Associate the
observation with that action even when the response arrives first.

**Acceptance criteria**

- [ ] Arm `waitForNavigation` and `waitForResponse` observers before the triggering action. Distinguish
      top-level navigation, fragment or history changes, frames and matching data responses. Define
      matching by URL, method and status without exposing secret headers.
- [ ] Test fast and delayed responses, repeating requests, a redirect chain, a stale response and a
      long-polling page. Keep network quiet or DOM stability optional, bounded and separate from an
      explicit value predicate.
- [ ] Run cancellation and timeout fixtures. Release observers on every exit and verify that no click is
      repeated. Document the capability matrix and a portable fallback based on rendered content.

## B16 Support controlled uploads and downloads on capable backends

[#467](https://github.com/skrapeit/skrape.it/issues/467) · P2 · 5–10 days · Requires [B11](interactions.md#b11-define-compatible-capability-checks-for-new-browser-operations) · Unblocks [B22](scale-and-output.md#b22-publish-the-verified-browser-and-extraction-support-matrix)

Allow an application to supply a known file and retrieve a requested receipt without giving a page
arbitrary filesystem access.

**Acceptance criteria**

- [ ] Make input bytes and output destinations caller-controlled. Bind collection to an explicit action
      and cap file count, size and duration. Reject unsupported backends before opening files or
      submitting anything.
- [ ] Test filenames with paths, duplicate names, interrupted transfers, oversized bodies and
      cancellation. Reject unsafe destinations and clean up partial results. Prove a single form
      submission.
- [ ] Start with a qualified local backend. Document permissions, storage ownership and the support
      matrix. Keep file operations disabled by default on hosted and agent surfaces.
