# Native HTTP and domBrowser for Kotlin applications

**Design implemented in staged builds** · [Native milestone](https://github.com/skrapeit/skrape.it/milestone/8) · [CLI roadmap](../cli/roadmap.md)

## Current status

The follow-up decisions record [desktop contracts](0005-desktop-contracts.md),
[HTTP](0006-desktop-http.md), [worker isolation](0007-native-dom-worker.md)
and [online qualification](0008-native-online.md). Desktop variants are
staged for macOS ARM64, Linux x64 and Linux ARM64. The CLI has separate
[development and packaging targets](../cli/roadmap.md#what-works-from-source).
Public releases require a separate decision for each product.

## Decision

Implement desktop Native HTTP and isolated DOM rendering in the Kotlin
library. The CLI consumes the same implementations as an ordinary
Kotlin application. Keep the [Kotlin 2.0.0 matrix](0001-kmp-first-release.md)
unchanged. Select the library release separately after validation.

Start with macOS ARM64 and glibc Linux x64. Qualify Linux ARM64 independently.
A successful link or a portable parser target is insufficient evidence of
working HTTP, process isolation or a supported distribution.

## What lives where

| Component | Responsibility |
| --- | --- |
| `:fetcher:base` and `:browser` | Portable requests, responses, typed steps, cookies and navigation contracts. Verify Native dependency variants first. |
| `:fetcher:async` | Native HTTP engine, TLS, response buffering limits, cancellation and ownership of clients. Expose a single-hop path so browser policies govern each redirect and resource. |
| `:browser:dom` | Share navigation, policy, protocol framing, quotas and lifecycle semantics. Platform adapters own executable discovery, isolation, private communication, deadlines and reaping. The Native host uses a socket pair. Keep the wire private. |
| DOM worker | Run the existing QuickJS renderer in a separate process. Keep network access with the host. A new document replaces the worker. |
| CLI | Select the provider and declare user grants and budgets. Supply the executable layout, arguments, formats and diagnostics. Reuse library behavior across shell and MCP. |

Validate this minimum module graph before widening existing publications.
If an engine's runtime dependencies prevent an offline application from
starting, isolate the engine in an optional adapter. Do not copy parser,
transport or rendering implementations into the CLI.

## How to build and consume it

Use a standalone Gradle build under `cli/` in this repository. Start with
a shared `:engine` and a native `:app`. Reuse the repository version catalog
and wrapper. For local development, explicitly substitute published coordinates
with matching checkout projects. For release rehearsals, disable substitution
and consume pinned, staged or published coordinates as an independent user.
Verify the resolved artifacts and test the same fixtures through both paths.

The [offline consumer](../../examples/published-kmp/parser) remains a control.
It must run without an HTTP engine or worker. Desktop Native consumers should
be able to select HTTP alone, offline DOM rendering or online DOM rendering
without depending on a CLI executable.

## Two process layouts

An ordinary library consumer supplies a matching verified worker through
an explicit installation or packaging mechanism. It owns its application
entry point. Never assume that relaunching a caller's binary starts a browser.

The [current CLI rehearsal](../../cli/dom/README.md#layout-and-isolation)
checks a companion executable and a worker embedded as verified bytes.
The latter writes a private temporary executable. A proposed alternative
dispatches the private role before parsing ordinary arguments and starts
a second isolated process from the CLI executable itself. A runtime isolation failure stops the request
regardless of packaging.

[Experiment #441](https://github.com/skrapeit/skrape.it/pull/441) exercises
the single-file layout with the existing renderer and a synthetic quote.
The test uses pipes, fixed actions and in-memory GET replies. It demonstrates
a process boundary and state across batches. It does not provide production
HTTP or a public Kotlin/Native browser API. Before recommending the layout,
verify executable identity across upgrades, direct invocation of the internal
role, hostile frames, cancellation, crash recovery, platform signing, sandbox
availability, installed paths and the cost of each package.

## Acceptance order

1. [#437](https://github.com/skrapeit/skrape.it/issues/437) verifies the shared
   targets, dependency metadata and compatibility boundaries.
2. [#438](https://github.com/skrapeit/skrape.it/issues/438) delivers native
   HTTP. In parallel [#439](https://github.com/skrapeit/skrape.it/issues/439)
   delivers a native host and offline sessions.
3. [#440](https://github.com/skrapeit/skrape.it/issues/440) joins them with
   independent consumers of staged artifacts. Use one controlled origin,
   a permitted navigation, a denied redirect and a delayed quote. Compare
   JVM and Native results, request counts, cookie boundaries and cleanup
   after cancellation. Verify ABI, publication inventory, license notices
   and existing consumers. Record the support matrix per engine and host.

The [agent preview](https://github.com/skrapeit/skrape.it/issues/420) requires
this qualification. The parser-only CLI preview can proceed independently.
