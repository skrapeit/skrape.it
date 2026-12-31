# CLI release rehearsals

**Candidate rehearsal only.** The tag for a CLI release has the form
`cli-vX.Y.Z`. Library versions and Maven Central are independent. There is
no public preview download in this change. The
[CLI preview workflow](../../.github/workflows/cli-preview.yml) never
creates a tag or GitHub Release. Pull requests get no signing identity.

## Combined HTTP and DOM candidate

Use [Native contracts](../../.github/workflows/native-contracts.yml) with
`cli_version=0.2.0` and `source` set to the full reviewed master SHA.
Leave both empty for a development run. The two hosts test the same
archives as the local [combined build](../README.md#build-and-try-it). Each runs the packaged
shop, replay, local MCP, named sessions and 1,000 worker cycles. Check the
log for peak child RSS, isolation, rejected stale revisions and cleanup.

For a versioned master run, only after both hosts pass, the workflow
compares all eight files with the original build digest and attests their
origin. Download the `combined-cli` artifact into a fresh directory and
enter its `cli-v0.2.0` subdirectory. Use the verification loop below
with `tag=cli-v0.2.0` and `workflow=native-contracts.yml`. Confirm the
manifest’s parser digest and worker SHA-256 against `skrape capabilities`.
A disposable test signature or GitHub provenance cannot replace Apple
signing and notarization. This workflow has no release or Maven permissions.

## Release notes for the 0.1.0 candidate

Extract local HTML from files or stdin and run multiple reviewed v1 recipes.
Validate fixtures, explain field evidence and compare or replay approved
snapshots offline. See the [package quickstart](QUICKSTART.md) and the
[separate task skill](../../skills/skrape-cli/SKILL.md). Preserve earlier CLI
versions and their saved runs together. Manifests reject version mismatches.

Qualification targets are macOS 26 on Apple Silicon and Ubuntu 24.04 on
x86-64 glibc. A passing job qualifies only its exact archive and host. No
support claim for older hosts, Windows, musl or emulation. HTTP and DOM
layouts are separate experiments. The local package needs neither of them.

## Rehearse a candidate

1. Require both CLI checks and the library checks on the reviewed PR. In the
   workflow select master, enter the full reviewed SHA and the proposed CLI
   tag. Keep the matching workflow run ID with the review. The previous tag
   script selects library releases on the first-parent history. Both
   increments start there. Automatic increments use the subjects of
   non-merge commits affecting library paths, including breaking-change
   footers. A range containing only CLI changes, including the agent
   evaluation, skips the bump. Changes confined to the version selector
   still run CI but skip snapshot publishing. Run
   `./gradlew -p tools/automation test --tests '*HistoryTest'` before considering a CLI tag. It creates
   local test tags only inside a temporary repository.
2. Each platform links the application at that version from source, records
   the external KLIB coordinates resolved by Gradle plus the runtime and
   source modules, and packages license texts, the CycloneDX inventory,
   skill, quickstart and examples. The runner verifies a detached signature
   with a disposable key and rejects tampering. That key is never distributed.
   The runner downloads the artifact again, compares every file to its build
   and repeats the commands outside the checkout with network access denied.
3. Only a manual master run in the upstream repository can attest to the
   files after both hosts pass. Download the two `preview-*` artifacts from
   that run into an empty directory and check the archive and all sidecars.
   Use the approved commit from review, independent of the downloaded files.

```sh
tag=cli-v0.1.0
workflow=cli-preview.yml
: "${approved_sha:?set the reviewed full master SHA}"
for host in macos-arm64 linux-x64; do
  name=skrape-$tag-$host
  for suffix in tar.gz json cdx.json sha256; do
    gh attestation verify "$name.$suffix" --repo skrapeit/skrape.it \
      --source-digest "$approved_sha" --source-ref refs/heads/master \
      --signer-workflow "skrapeit/skrape.it/.github/workflows/$workflow" || exit 1
  done
  shasum -a 256 -c "$name.sha256" || exit 1
done
```

These provenance checks require online access. The extracted command runs
offline. The per-host manifest pins a versioned download URL, byte length,
archive, executable and inventory digests, source identity and supported
contracts. It describes the intended URL before promotion.

## Promotion gates

The macOS linker signature is a development check. Before distribution,
require the approved Developer ID, notarization and an offline first launch
of the quarantined payload. Any change to the executable requires repackaging,
new checksums, a new full rehearsal and new attestations. Confirm the
downloaded files after staging. Stop on a missing or inconsistent result.

After separate release approval, the maintainer must bind the exact
`cli-vX.Y.Z` tag to the approved SHA. Create a GitHub **draft prerelease**
with `gh release create "$tag" --verify-tag --draft --prerelease --latest=false`
and only the eight verified files and reviewed release notes. Keep the
prerelease flag and `--latest=false` on publication to preserve the default
library release. Repeat the checks above for the downloaded assets. Never
select a CLI artifact through the repository's latest-release URL.
