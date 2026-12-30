# How to distribute the CLI

[Roadmap](roadmap.md) · [Agent workflow](agent-workflow.md) · [Browser design](browser.md)

**Release plan.** Names, packages and platform combinations below are targets.
No CLI download or registry listing is announced here. Check namespace ownership
before publishing installation commands. Keep one project, one executable name
(`skrape`) and a CLI version independent of the Kotlin artifacts.

For a local test of npm, pnpm, the Homebrew formula, a fixture-only
MCPB server and a non-root Linux image, see the [delivery pilots](../../cli/release/pilots/README.md).
The packages are private. Public promotion still requires the checks below.

For current artifacts see the [local rehearsal](../../cli/release/README.md)
and [DOM packaging tests](../../cli/dom/README.md). The rehearsal uses a
temporary test key. A production signing identity, approval and checks of
a downloaded candidate are still required.

## What to download

Publish release assets in [skrapeit/skrape.it](https://github.com/skrapeit/skrape.it/releases)
and a versioned CLI download page under the project documentation. Lead with
the OS, CPU, required system libraries, available engines and a **copy, verify,
run** example. Offer an offline fixture and its expected result next to the
download. Include the same fixture in the release. Mark untested combinations
explicitly. Never silently choose an architecture or install a provider.

- **Local preview.** One signed executable per initial target. No global
  installation, account, JVM, Node, browser or runtime download. Test offline
  with a cold application cache and the actual downloaded file.
- **Agent preview onward.** Offer one download per qualified platform with
  the isolated DOM provider. Prefer the [single-executable layout](../decisions/0004-native-http-and-dom.md#two-process-layouts)
  once isolation, upgrades, signing and cleanup pass on that platform. The
  alternative package contains a matching private worker and sandbox policy.
  Verify executable identity and symlink handling in both layouts. Never
  search the caller's working directory or download a worker on first use.
- **Every release.** A signed machine-readable manifest pins artifact URL,
  OS, CPU, libc where relevant, size, digest, source commit, version, supported
  contract versions, provider versions and minimum host requirements. Include
  checksums, license notices, software bill of materials, build provenance and
  upgrade notes. Document verification with a pinned trust identity, including
  how to take verification material to an offline environment.

The first compatibility test is a static extraction without the worker.
Adding HTTP must preserve that path even when optional transport libraries
are absent. Inspect dynamic dependencies on a clean host. If eagerly linked
libraries prevent startup, separate the transport or keep that target offline.

## Platform decisions

| Host | First target | What must be demonstrated |
| --- | --- | --- |
| macOS ARM64 | Local and full | Determine the actual OS floor for the executable. For DOM start with macOS 14+ and the [current sandbox](../../browser/dom/README.md#supported-hosts). Sign nested code, [notarize](https://developer.apple.com/documentation/security/notarizing-macos-software-before-distribution) and test the quarantined download, including offline first launch. |
| glibc Linux x64 | Local and full | Declare the measured libc floor. Test two clean distribution versions, TLS trust and isolated DOM with synchronized seccomp support. |
| glibc Linux ARM64 | Second qualification group | Run on ARM64 hardware. Repeat the Linux checks and container tests before publishing a support badge. |
| Windows x64 | Candidate for local first | Test a signed ZIP, PowerShell and redirected stdin, Unicode paths, line endings and cancellation. Qualify HTTP separately. Do not list isolated DOM without a tested isolation implementation. |
| WSL, musl Linux, Intel Mac, Windows ARM64 and Wasm | No initial support promise | Evaluate WSL as its own Linux environment. Request evidence of demand before adding other targets. The [parser target list](../../html-parser/README.md#platforms) alone is insufficient. |

Publish a matrix per release. Each cell records the exact OS and runner,
architecture, channel, feature, pass or failure, limitation and evidence link.
Mark capabilities **verified**, **experimental**, **unsupported** or
**untested**. At runtime distinguish policy denial from a missing provider.

## Where people and agents find it

| Order | Channel | Deliverable and release condition |
| --- | --- | --- |
| 0.1 required | GitHub Releases and project docs | Canonical assets, version-pinned links, CLI changelog, manifests, offline tutorial and a troubleshooting path. Never point a CLI install at the repository's generic latest release. |
| 0.1 required | [Agent Skills](https://agentskills.io/specification) | Versioned [`skills/skrape-cli/SKILL.md`](../../skills/skrape-cli/SKILL.md) and skill archive. Test discovery alongside `skrapeit` for Kotlin. Keep setup separate from task execution. |
| 0.2 required | Local MCP over stdio | From the repository root, grant [one capture](../../cli/mcp/README.md) with `skrape mcp --document shop=cli/contracts/v1/examples/a.html`. Publish tested host configuration, permissions, versions and uninstall steps. No long-running public listener. |
| Beta pilot | [Homebrew tap](https://docs.brew.sh/Taps) | Candidate `skrapeit/tap/skrape` for qualified Mac and Linux hosts. Pin the verified archive. Test the symlink, worker lookup, upgrades and removal. |
| Beta pilot | [npm](https://docs.npmjs.com/cli/v11/configuring-npm/package-json/) | Candidate `@skrapeit/cli` with a thin launcher and exact optional OS, CPU and libc packages. Support a version-pinned one-off invocation for Node hosts. Test omitted optional packages, offline cache, exit codes and signals. No postinstall binary downloads. Prefer [trusted publishing](https://docs.npmjs.com/trusted-publishers/). |
| Beta pilot | [MCPB](https://github.com/modelcontextprotocol/mcpb/blob/main/MANIFEST.md) and [MCP Registry](https://modelcontextprotocol.io/registry/package-types) | Use the native server for compatible desktop clients. Verify the namespace, platform selection, manifest, executable bits and signing. Pin the release URL and `fileSha256` in registry metadata. Keep manual stdio setup available. |
| Beta pilot | [GHCR](https://docs.github.com/en/packages/working-with-a-github-packages-registry/working-with-the-container-registry) and CI | Candidate `ghcr.io/skrapeit/skrape`, non-root and pinned by digest. Run a read-only offline fixture without credentials or network. Publish a pinned workflow example. Advertise DOM only where default container isolation permits it. |
| After Windows qualification | [WinGet](https://learn.microsoft.com/en-us/windows/package-manager/package/manifest) | Start with the direct ZIP. Pilot a package manifest once signing, update, PATH handling, uninstall and host requirements are proven. |
| On measured demand | Python wheels for pipx or uv, native host plugins, additional registries | Require a documented onboarding gap, a named maintainer and the same release tests. Prefer a versioned adapter over duplicating the evaluator. |

For the first agent trials, target a Codex shell with the skill and a second
shell or local MCP host such as Claude Code. Also test a desktop client before
advertising MCPB. Run both integration modes on both evaluation hosts where
available. If a capability is absent, mark the cell unavailable and replace
the host for paired comparisons. Test Moli, Lightpanda and Obscura as
**capture producers** separately. Offer plain stdin first. Publish a named
integration only for a tested upstream version and platform.

## Promote the same build

1. **Protect library releases first.** The [version selector](../../.github/scripts/library-base.sh)
   filters the previous tag and commit subjects for the [library workflow](../../.github/workflows/release.yml).
   Run the [history tests](../../cli/release/test-history.sh) with a newer CLI
   tag and mixed and CLI-only ranges. Keep workflow permissions, changelogs
   and concurrency groups separate. Keep the repository's default release on the library using
   [explicit release metadata](https://docs.github.com/en/rest/releases/releases#create-a-release).
2. **Build once.** Pin the source revision, dependencies and build tools.
   Run the shared corpus and platform tests. Sign and finish platform-specific
   processing before hashing. Stage the resulting payloads and [attest their
   origin](https://docs.github.com/en/actions/concepts/security/artifact-attestations).
   Verify the digest and expected publisher and workflow independently.
3. **Test as a consumer.** Use clean users outside the checkout. Test cold
   startup, no-execute directories, paths with spaces, denied permissions,
   HTTPS trust, missing worker, interrupted jobs and previous-version upgrades.
   Record binary size, startup p50 and p95, peak resident memory, wall time,
   requests, bytes and output equality against pinned inputs. Separate
   acquisition time from evaluation time.
4. **Promote with a maintainer decision.** Stage a draft with all assets.
   Verify the exact downloadable bits. Publish previews explicitly as
   prereleases. After promotion, download and verify again before updating
   package channels or docs. Compare installed payload digests with the
   manifest. Record wrapper or image digests separately. Run the same
   positive, negative, replay and teardown fixtures per channel.
5. **Recover without rewriting history.** Assign a responsible maintainer
   and last known good version to each promoted route. Stop promotion on a
   mismatch. Withdraw a broken channel, mark affected versions, publish safe
   pinning or disablement instructions and rotate compromised credentials if
   needed. Correct the problem in a new version. Rehearse a partial registry
   outage, a revoked worker and a downgrade using saved recipes. Never silently
   auto-update an agent's pinned execution environment.

## Minimum public documentation

One install page should lead directly to three tested paths. **Try locally**
uses a tiny file, a wrong selector and its explanation. **Use with an agent**
shows the skill and stdio setup, tool choice, allowed inputs, cleanup and
expected first result. **Run again in CI** demonstrates a pinned version,
offline tests, a deliberate failure and a reviewed rule change. Keep versioned
JSON Schemas, reference examples, release evidence, limitations and the
private vulnerability reporting route reachable from each path.
