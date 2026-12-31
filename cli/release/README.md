# CLI 0.2.0 Developer Preview

The Developer Preview tag is `cli-v0.2.0`. It ships the public HTTP client,
embedded domBrowser worker, sessions and local MCP. The [offline 0.1.0 workflow](../../.github/workflows/cli-preview.yml)
is a comparison build. The [agent study](../../tools/cli-evaluation/README.md)
has a separate decision. CLI tags do not change the Maven version.

## Rehearse without Apple credentials

Start from a fresh checkout on Apple Silicon with [JDK 25 and Xcode](../../CONTRIBUTE.md).
Use empty output directories so files from different builds cannot mix.

```sh
export DEVELOPER_DIR=/Applications/Xcode.app/Contents/Developer
./gradlew -p tools/automation test buildCli
./gradlew -p tools/automation prepareCliProbes
./gradlew -p tools/automation rehearseMacDisk
```

The development DMG in `cli/build/disks/cli-v0.2.0-dev` is for testing only.
The check mounts it read-only, compares the payload, copies the executable,
ejects the volume and exercises the copy. Never ship this image or its test keys.

[Native contracts](../../.github/workflows/native-contracts.yml) compares the
companion and embedded layouts. Only the single executable with the embedded
worker and public transport can be distributed. Keep the existing library
worker protocol and isolation boundary. The self-launch prototype handles
a narrower offline fixture. The loopback transport, malformed worker and
previous version live outside the release assets.

| Check | Evidence to keep |
| --- | --- |
| macOS 26 ARM64 and Ubuntu 24.04 x64 glibc | Archive and executable hashes, cold extraction, 1,000 opens across 125 owners, up to four live pages, stale revisions, expiry, cancellation, worker loss, directory and child cleanup. Child peak RSS must stay below 256 MiB. |
| Fresh download on each runner | Original eight-file digest, manifest, archive members, worker inventory, renamed executable, empty search path and fresh home. Verify saved runs survive upgrade, rollback and removal. |
| Failure cases | Reject a broken worker frame within four seconds, before the worker exchange timeout. Static extraction still works. Reject ungranted access and sensitive output. Check page, recipe, source, row, scalar and action limits below, at and above each maximum. |
| Public network | Only release branches in this repo and versioned master runs test HTTPS against our docs with explicit grants. Verify status, URL, heading and coverage through HTTP and DOM. |
| Component inventory | Match the four [static archive hashes](static-libraries.json) against Ktor's resolved cinterop inputs. Review versions and [license texts](licenses) on each change. Check the worker digest, QuickJS-NG, polywasm, runtime and resolved KLIBs in CycloneDX. |

Keep both `cli-checks-*` JSON reports with the run ID and the lifecycle summaries.
The reports include only versions, hashes, thresholds and test outcomes. Inspect
the reports within 30 days and retrieve build artifacts within seven days.
The wider [resource matrix](https://github.com/skrapeit/skrape.it/issues/432)
remains tracked separately. Stop promotion on isolation failures, leaks,
unexpected dependencies or unresolved high-impact findings.

## Build the reviewed revision

After review and merge, use the full approved master SHA from review.
Keep a clean checkout at that exact revision. Record the successful run ID
as `CLI_RUN_ID`. If master moves, review the new revision and restart.

```sh
export CLI_APPROVED_SHA='<reviewed full master SHA>'
gh workflow run native-contracts.yml --ref master -f cli_version=0.2.0 -f source="$CLI_APPROVED_SHA"
```

This run checks the two native archives, builds the Homebrew bottles and
installs them on fresh macOS and Linux runners. Both exercise install,
upgrade, rollback, replay, DOM and removal. The attestation job signs
the original archives and the separate ten-file `cli-distribution` set.
Review the job summaries and compare the reported SHA-256 of `SHA256SUMS`
with the manifest downloaded independently.

## Publish Linux and Homebrew

This is the 0.2.0 distribution path. The tag is immutable. Keep the GitHub
release a prerelease and never select it as the library's latest release.

```sh
gh run download "$CLI_RUN_ID" --name cli-distribution --dir reviewed
(cd reviewed && shasum -a 256 -c SHA256SUMS && shasum -a 256 SHA256SUMS)
export CLI_DISTRIBUTION_DIGEST='<reviewed SHA-256 of SHA256SUMS>'
git tag -a cli-v0.2.0 "$CLI_APPROVED_SHA" -m 'skrape 0.2.0 Developer Preview'
git push origin refs/tags/cli-v0.2.0
gh workflow run cli-release.yml --ref master -f source="$CLI_APPROVED_SHA" \
  -f run_id="$CLI_RUN_ID" -f digest="$CLI_DISTRIBUTION_DIGEST"
```

[Publication](../../.github/workflows/cli-release.yml) verifies the successful
workflow, revision, tag, exact filenames, hashes and attestations. It creates
a draft, compares the downloaded files and publishes only matching bytes.
An existing release causes creation to stop. Inspect any existing draft
before retrying. Do not move the tag or overwrite public assets.

After successful public verification, copy the attested `skrape.rb` unchanged
into `Formula/skrape.rb` in [the tap](https://github.com/skrape-it/homebrew-tap).
Review and test that change in the tap. The release job has no write access
there. Keep the two repositories' credentials separate. Verify a fresh
installation using the [public instructions](../../docs/cli/distribution.md).

## Future Apple distribution

The following procedure is a rehearsal for an Apple-signed channel.
It uses the original 0.2.0 test inputs. Before offering a DMG, assign
a **new** version to the Apple tasks and draft workflow. Never execute
its tag or promotion steps for the Homebrew preview.

### Sign on a trusted Mac

Use a [Developer ID Application](https://developer.apple.com/help/account/certificates/create-developer-id-certificates/)
certificate and private key in the local login keychain. Check that the team
has one valid matching identity. Store the [app-specific password](https://support.apple.com/en-us/102654)
at the interactive prompt. No Apple secret belongs in Git, CI or Gradle.

```sh
export DEVELOPER_DIR=/Applications/Xcode.app/Contents/Developer
export APPLE_TEAM_ID='<ten-character team ID>'
security find-identity -v -p codesigning
xcrun notarytool store-credentials skrape-cli --apple-id '<Apple Account email>' --team-id "$APPLE_TEAM_ID"
```

The next task sends the signed executables and disk image to Apple.
Run it only with release authorization.

```sh
export CLI_RUN_ID='<successful Native contracts run ID>'
./gradlew -p tools/automation signMacPreview
./gradlew -p tools/automation stageCliDraft
```

Sign the worker with hardened runtime and timestamp before hashing and
embedding it. Sign the host and submit both executables together. Sign,
notarize and staple the DMG. [Apple's stapling rules](https://developer.apple.com/documentation/security/customizing-the-notarization-workflow)
make the disk image the offline first-launch path. Test the final archive,
the mounted image and 1,000 cycles on the copied executable.

`stageCliDraft` checks the approved CI run, Linux provenance, matching
parser, Apple identity and ticket, then compares every archive member with
the signed DMG. Review the ten files in `cli/build/draft/cli-v0.2.0`
and record the printed `CLI_PAYLOAD_DIGEST` independently.

### Apple promotion gates

Use the [separate Apple draft verification](../../.github/workflows/cli-draft.yml)
for the signed channel. It expects two complete archives plus the DMG and
its checksum. Compare the ten remote files to the independent digest using
`verifyCliDraft`. Keep the Mac identity, notarization and offline checks
independent of the Homebrew workflow.

On fresh target machines, download through a browser and verify the exact
hashes on a separate machine. For the Mac, confirm the DMG has the quarantine
attribute before disconnecting. Open it offline with Gatekeeper enabled,
copy the executable, eject the disk and run the [quickstart](../dom/SINGLE.md)
without a browser, JVM or toolchain. Test the archive separately with network
available for Gatekeeper. Never clear quarantine to make a test pass.
Repeat the [lifecycle test](../dom/qualify.py) on the final bytes on each
[specified host](hosts.json). Record results and OS versions with the review.

Any byte change invalidates the approval. Rebuild, sign, retest and attest
again. Only publish the verified draft after a separate release decision.
Keep the prerelease flag and `--latest=false`. Download and verify again
after publication. For suspected renderer failures stop distribution,
disable affected registrations, advise rollback and follow the
[private reporting instructions](../dom/SINGLE.md#if-a-renderer-fails).
