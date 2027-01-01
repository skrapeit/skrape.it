# CLI delivery roadmap

[Product goal](README.md) · [Epic #408](https://github.com/skrapeit/skrape.it/issues/408) · [Distribution](distribution.md)

## What works from source

For the packaged CLI, see [0.2.0 installation and support](distribution.md).

| Capability | Use it | Current scope |
| --- | --- | --- |
| Local HTML, evidence, replay, regression tests | [First job](first-job.md) | macOS ARM64 and glibc Linux x64 |
| Public HTTP and scripted pages | [Combined binary](../../cli/dom/SINGLE.md) | Explicit network access, isolated DOM worker |
| Live pages | [Session guide](../../cli/dom/session.md) | Four named pages per owner. Separate grants, timeouts and revisions |
| Local agent integration | [MCP](local-mcp.md) · [Skill](../../skills/skrape-cli/SKILL.md) | Stdio, host-bound inputs, bounded evidence |
| Listings | [Vacancies example](../../cli/http/listings.md) | Experimental coverage and change detection |

## Release decisions

The [0.2.0 Developer Preview](distribution.md) ships through Homebrew and a Linux archive.
It combines HTTP, domBrowser, sessions and local MCP in one executable per
host. Use the offline 0.1.0 build only for comparison and rollback tests.
CLI releases have their own tags and leave the Kotlin version unchanged.

| Milestone | Before promotion |
| --- | --- |
| [0.2.0 · Developer Preview](https://github.com/skrapeit/skrape.it/milestone/5) | [Verify attested downloads](https://github.com/skrapeit/skrape.it/issues/414), [qualify the embedded worker](https://github.com/skrapeit/skrape.it/issues/426) and check first launch, upgrade, rollback and removal. |
| [Agent evaluation](https://github.com/skrapeit/skrape.it/issues/420) | Measure real agent choice separately before making claims about adoption, accuracy or savings. |
| [0.3.0 · Distribution](https://github.com/skrapeit/skrape.it/milestone/7) | Run [isolation and resource checks](https://github.com/skrapeit/skrape.it/issues/432), test upgrade and rollback, [decide which channels to support](https://github.com/skrapeit/skrape.it/issues/436). |
| [1.0.0 · Stable](https://github.com/skrapeit/skrape.it/milestone/6) | Publish the [host matrix](https://github.com/skrapeit/skrape.it/issues/421), check [cross-version compatibility](https://github.com/skrapeit/skrape.it/issues/423) and [rehearse a release](https://github.com/skrapeit/skrape.it/issues/424). |

## Node and agent distribution

- [#433](https://github.com/skrapeit/skrape.it/issues/433) shipped
  [npm, npx and pnpm](distribution.md#npm-and-npx) for both supported platforms.
- [#434](https://github.com/skrapeit/skrape.it/issues/434) delivered the
  [npm-backed MCP Registry entry](https://registry.modelcontextprotocol.io/?q=io.github.skrapeit%2Fskrape).
  [Set up a client](local-mcp.md#configure-your-client) or
  [review the release checks](../../cli/release/agents/README.md#review-an-mcp-registry-version).
  Independent agent evaluation and signed desktop bundles remain separate work.

## How to measure agent value

Compare the existing browser alone, the browser with the task skill and
CLI, and the same task through MCP. Use held-out tasks on two real hosts,
include negative controls and measure first runs separately from repeats.
Record incomplete results and unsupported winners. The
[study harness](../../tools/cli-evaluation/README.md) specifies budgets,
minimum sample sizes and reporting. Synthetic fixtures verify the scoring
code. They cannot establish real tool adoption.

## Library boundary

The [CLI build](../../cli/README.md#keep-the-library-independent) consumes
public Kotlin APIs. A [private repository from a fixed revision](../../cli/dom/README.md#build-against-a-pinned-library)
provides the Native HTTP and DOM variants outside the Kotlin 2.0.0 Central matrix.
A CLI release using those contracts needs no Maven publication. A new platform
needs its own runtime tests. The [self-host experiment](https://github.com/skrapeit/skrape.it/pull/441)
remains separate from the embedded worker used here.

[HTTP and DOM decisions](../decisions/0004-native-http-and-dom.md) · [Online contracts](../decisions/0008-native-online.md)
