# Qualify Node packages and local agent hosts

The [agent workflow](../../../.github/workflows/cli-agents.yml) rehearses distribution
of the [published CLI](../../../docs/cli/distribution.md). It never publishes or
logs in to npm or the MCP Registry. The proposed npm names are **unpublished**.
Use Homebrew or the verified Linux archive for normal installations.

## Reproduce the checks

Use JDK 25, Node 26.3.0 with npm 11.16.0, OpenSSL and an authenticated GitHub
CLI. Start with a clean output directory. Review the release tag, source commit
and SHA-256 of `SHA256SUMS` in [release.json](release.json) independently.

```sh
gh release download cli-v0.2.0 --repo skrapeit/skrape.it --dir distribution
for file in distribution/*; do
  gh attestation verify "$file" --repo skrapeit/skrape.it \
    --source-digest d2cc1c973ae6765afb45ffebd040526316f8004f \
    --source-ref refs/heads/master \
    --signer-workflow skrapeit/skrape.it/.github/workflows/native-contracts.yml || exit 1
done
CLI_DISTRIBUTION=distribution ./gradlew -p tools/automation stageCliAgents
mcp-publisher validate cli/build/agents/server.json --offline
npm ci --prefix cli/release/agents --ignore-scripts --no-audit --no-fund
npm test --prefix cli/release/agents
```

The Gradle task checks the pinned release inventory, manifests, executable
hashes and SBOMs. It unwraps the macOS bottle and Linux archive. Each native
package carries the original worker, licenses, samples and isolation policy.
The launcher forwards argv, stdio and signals. It checks the package version
and executable digest before launch. The package lock and release attestations
protect different boundaries. Replacing a launcher and its target list together
would invalidate the reviewed package integrity.

The tests use a private loopback registry on port 4873, fresh homes and
disabled install scripts. No fallback to a global `skrape` is required.
Copy the sample job directory to a workspace before running it. On Linux,
pnpm can hard-link files to its store. The CLI rejects hard-linked job files.
The Linux job passes both lockfiles to macOS. The private `baseline/` changes
only the wrapper version to exercise upgrades, rollback and removal against
identical native bytes. The separate native workflow tests cross-version replay.
The pnpm 12.31.0 check uses an explicit `pnpm update` for an existing
dependency. The MCPB test tools pin patched transitive dependencies through
npm overrides. These development dependencies never ship in the launcher.

## What the clients prove

The lockfile pins OpenCode 1.18.30, Codex CLI 0.166.0 and MCPB 2.1.2.
Each test registers two servers and both skills in a fresh directory, then
removes them. No model request, user configuration or registry login is needed.

- OpenCode checks discovery, local connections and removal. Codex also calls
  the tools, checks an unapproved handle, traces a price and runs a five-step
  session with a stale revision check. The two servers receive no network grants.
- The MCPB demo opens only the bundled offline shop. The test verifies an
  ephemeral signature against its own certificate and rejects modified content.
  No test key is distributed or installed as a system trust anchor.
- To inspect the two discovered skill catalogs, set `CLI_CATALOG_DIR` to an
  empty absolute directory before testing. Only names and descriptions are
  written. Use the tasks in [selection.json](selection.json) in separate
  conversations, withholding the expected choices. Include a no-skill option.
  Record versions, permissions, time to first verified result and wrong choices
  separately from [the held-out study](../../../tools/cli-evaluation/README.md).

## Selection smoke test

On Apple Silicon, we ran the six prompts from [selection.json](selection.json)
against the two catalogs above using Apple's on-device SystemLanguageModel.
We supplied only names and descriptions, a new context per prompt, greedy
sampling and a 24-token response limit. No file, network or tool access
was granted to the model. The first run incorrectly chose the CLI for web
discovery. After clarifying the CLI prerequisites and allowing an explicit
`none` choice for ordinary search and reading, each catalog yielded two CLI
choices, two Kotlin choices and two abstentions as expected.

We repeated the six tasks in fresh profiles on macOS 27.2.1 using each
client's local provider configuration. Both requests contained the two
descriptions without the full skill instructions. A loopback adapter checked
these entries and sent only the two descriptions, names and task to the
on-device selector. All 12 choices matched the development cases.

For a separate cold CLI check, we downloaded the pinned 0.2.0 Apple Silicon
bottle afresh for each installed client, verified its SHA-256, extracted the
files and configured a fresh profile. After the same local selection step,
a scripted driver called the document and session tools through the client
(Codex app server or OpenCode with local tool-call responses). We used the
offline files, no network grants, 14 calls and a 48-second client timeout.
Times below are cumulative seconds from starting the CLI download.

| Installed client | Verified download | Selection | First verified field evidence | Session closed |
| --- | ---: | ---: | ---: | ---: |
| Codex 0.166.0 | 1.27 | 2.16 | 3.34 | 3.71 |
| OpenCode 1.18.30 | 1.75 | 4.58 | 4.68 | 5.03 |

One run per client with different download times cannot rank their speed.
The tools were scripted after selection. These checks do not measure
the default model of either client. [#420](https://github.com/skrapeit/skrape.it/issues/420)
tracks first results from cold installations and end-to-end choice on unseen tasks.

## Publication decision

Defer public npm and MCP Registry installation pending [#433](https://github.com/skrapeit/skrape.it/issues/433),
[#434](https://github.com/skrapeit/skrape.it/issues/434) and the [distribution decision](https://github.com/skrapeit/skrape.it/issues/436).
Keep the existing native channels until the following checks pass.

1. The maintainer confirmed write access to the `@skrapeit` scope. Before
   staging, check the signed-in publisher's permissions for `@skrapeit/cli`,
   `@skrapeit/cli-darwin-arm64` and `@skrapeit/cli-linux-x64` in npm.
   Check the independent GitHub publisher identity for `io.github.skrapeit/skrape`.
   A missing package or a local schema check proves no ownership.
2. Review native redistribution, including the ad hoc macOS signature.
   Approve a specific release and recheck all three tarballs. Only `npm/`
   contains candidates. Never promote `baseline/` or a test-signed MCPB.
3. With explicit release approval, bootstrap scoped public packages using
   [staged publishing](https://docs.npmjs.com/staged-publishing/). Even staging
   a new name creates a public placeholder. Release the two platform packages
   first, verify them from clean caches, then approve the launcher. Use 2FA and
   [trusted publishing](https://docs.npmjs.com/trusted-publishers/) for future
   releases. Do not store an npm token in the workflow.
4. Verify the npm `mcpName` and the registry namespace, run online registry
   validation against that exact version, and test the signed desktop bundle
   with a trusted publisher identity. Keep installation opt-in. Repeat the
   [host checks](../../../docs/cli/local-mcp.md) after installation and removal.
