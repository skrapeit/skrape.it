# Qualify Node packages and local agent hosts

The [agent workflow](../../../.github/workflows/cli-agents.yml) rehearses distribution
of the [published CLI](../../../docs/cli/distribution.md). It never publishes or
logs in to npm or the MCP Registry. The [npm workflow](../../../.github/workflows/cli-npm.yml) requests approval
only after both hosts pass. Homebrew and the Linux archive remain available.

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

## Publish the npm preview

Use the approved [native release](../README.md) and its reviewed
[pin](release.json). The [release build](../build.gradle.kts) supplies the npm
scope, binary, tap and MCP name. With the verified distribution from above,
`stageCliNpm` produces only the three tarballs and checksums in `cli/build/npm`.
`stageCliMcp` produces only metadata and desktop bundles in `cli/build/mcp`.
`stageCliAgents` creates both plus a **private** upgrade fixture for CI.
Start each task in a fresh output directory. Never upload the fixture.

### First release

Check scope access and enable npm 2FA. Bootstrap the three names from a
maintainer session outside CI. Use only a reviewed commit with successful
[agent distribution checks](../../../.github/workflows/cli-agents.yml).
Compare the tarballs with the checksums in that run's artifact. The first
[staging](https://docs.npmjs.com/staged-publishing/) creates a public placeholder.

```sh
CLI_DISTRIBUTION=distribution ./gradlew -p tools/automation stageCliNpm
node cli/release/agents/publish.mjs rehearse cli/build/npm
node cli/release/agents/publish.mjs platforms cli/build/npm
```

The rehearsal checks the public registry without credentials. It verifies
the integrity and downloaded bytes of existing versions before running
`npm stage publish --dry-run` for missing versions. A mismatch stops the run.

Review and approve both native packages on npm with 2FA. Wait for registry
propagation. The launcher step checks the integrity and downloaded bytes
of both platforms before staging. Approve the launcher on npm, then verify.

```sh
node cli/release/agents/publish.mjs launcher cli/build/npm
node cli/release/agents/publish.mjs verify cli/build/npm
```

### Subsequent releases

Configure an [npm trusted publisher](https://docs.npmjs.com/cli/v11/commands/npm-trust/)
for each of `@skrapeit/cli-darwin-arm64`, `@skrapeit/cli-linux-x64` and
`@skrapeit/cli`. Grant **stage publish only** to `skrapeit/skrape.it` and
`cli-npm.yml`. No npm token belongs in GitHub or this repository.

Dispatch [Stage CLI packages for npm](../../../.github/workflows/cli-npm.yml)
from master with the pinned CLI version. Run `platforms`, approve both packages,
then run `launcher`, approve it and run `verify`. Each dispatch requalifies
both hosts. A published version with different bytes stops the release.
Inspect pending stages before retrying and reject incorrect ones on npm.
Never replace a released version. Use a new version for corrections.

The MCP Registry and desktop bundles remain deferred pending
[#434](https://github.com/skrapeit/skrape.it/issues/434). Verify namespace
ownership and a trusted signing identity independently before publication.
