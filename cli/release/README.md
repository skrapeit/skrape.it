# CLI 0.2.0 Developer Preview

The first public candidate is `cli-v0.2.0`. It ships the public HTTP client,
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

This manual run attests eight rehearsal files. Keep the four **Linux** files
from this run unchanged. The Mac build has to change when the worker is
signed. Neither the workflow nor the Gradle tasks create tags or releases.

## Sign on a trusted Mac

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

## Promotion gates

After explicit tag and draft approval, bind a new tag to the approved SHA.
Never move an existing tag. Keep the library as the default GitHub release.

```sh
tag=cli-v0.2.0
export CLI_PAYLOAD_DIGEST='<reviewed ten-file digest>'
git tag -a "$tag" "$CLI_APPROVED_SHA" -m 'skrape 0.2.0 Developer Preview'
git push origin "refs/tags/$tag"
gh release create "$tag" --verify-tag --draft --prerelease --latest=false \
  --title 'skrape 0.2.0 Developer Preview' --notes-file cli/release/0.2.0.md cli/build/draft/"$tag"/*
gh workflow run cli-draft.yml --ref master -f source="$CLI_APPROVED_SHA" -f digest="$CLI_PAYLOAD_DIGEST"
```

Wait for [draft verification](../../.github/workflows/cli-draft.yml).
The workflow compares all ten remote files to the approved digest and attests
that comparison. The Linux build has separate build provenance. The macOS
publisher is identified by the Apple certificate. The draft job never
checks out code, executes a downloaded program or publishes a release.

```sh
export CLI_ASSETS="$(mktemp -d)"
gh release download "$tag" --dir "$CLI_ASSETS/$tag"
./gradlew -p tools/automation verifyCliDraft
```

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
