# Rehearse delivery from a combined native build

These local pilots consume the same two archives as the DOM tests. They do
not publish, install globally, reserve names or establish publisher identity.
Keep the generated output private. Use an empty destination, JDK 25, Python 3 for the independent consumer checks
and the [combined build](../../dom/README.md) from a trusted checkout.

For npm, pnpm, MCPB signatures and installed clients, use the
[agent distribution checks](../agents/README.md) against the published assets.

## Stage the files

Pin a reviewed commit in CI. Supply the two reviewed archive SHA-256 values
and the trusted public key independently of the files being tested. The
test workflow creates a temporary signing key. That key is valid only for
a rehearsal from that build. Never treat a key delivered by a download as
evidence of who made the download.

```sh
REVIEWED_KEY="$reviewed_key" MAC_DIGEST="$mac_digest" LINUX_DIGEST="$linux_digest" \
  ./gradlew -p tools/automation stagePilots
python3 -B cli/release/pilots/check.py build/channel-test
```

The check requires Node.js, npm, pnpm and Ruby locally. It uses public
fixtures only. Both native tarballs enter a fresh offline lockfile so
`npm ci` can resolve optional packages from either architecture. The
launcher verifies the selected executable, forwards arguments and signals,
and fails if the package is missing or changed. Test installation, lockfile
reuse, removal, omitted optional dependencies and a tampered executable in
temporary directories. The project and all pilot packages are private.

The Homebrew formula points to local archives. Its syntax is checked.
Copy it to a disposable tap on an isolated test host to test linking,
upgrades and removal before choosing a public tap. A versioned transfer
needs immutable HTTPS URLs and approved digests.

Each native MCPB contains the matching executable and one fixture.
The local test reads the ZIP metadata and runs the declared stdio command.
It grants only the example page, recipe and plan. Test a real desktop
client before recommending installation. Choose by CPU as well as OS.
Archive checksums are generated alongside the bundles. The separate agent checks cover test signing, metadata and removal.
Public signing and namespace verification remain release decisions.

## Test an isolated Linux image

```sh
docker build --platform linux/amd64 --network=none --iidfile build/pilot.id build/channel-test/linux-x64
python3 -B cli/release/pilots/image.py "$(cat build/pilot.id)" build/channel-test
```

The image uses a pinned Ubuntu base and the unmodified Linux x64 payload.
Run as UID 65534 with closed stdin, no network, a read-only root and a
small temporary filesystem. Confirm binary equality and the static result.
If the worker cannot isolate, require the unavailable diagnostic and keep
this host static-only. Never relax the profile. Test on a native Linux x64
host before considering registry publication.

## Check a regression in CI

Use the verified binary from the same directory throughout. Before using
any online source, run this against the public fixture. It expects exit 3
for a changed price. Do not upload the temporary inputs or print page data.

```sh
set -eu
test -x build/channel-test/linux-x64/payload/skrape
export PATH="$PWD/build/channel-test/linux-x64/payload:$PATH"
work=$(mktemp -d)
cp cli/contracts/regression/*.json cli/contracts/regression/*.html "$work/"
skrape run "$work/job.json" --save "$work/baseline" --save-inputs >/dev/null
skrape replay "$work/baseline" --offline >/dev/null
skrape test "$work/job.json" --against "$work/baseline" --key id >/dev/null
cp cli/contracts/regression/amount.html "$work/offer.html"
code=0
skrape test "$work/job.json" --against "$work/baseline" --key id >/dev/null || code=$?
test "$code" -eq 3
```

For rollback, remove only the disposable staging directory and test image
and restore the previously verified digest. No registry is contacted by the
CLI. Promotion needs independent signed artifacts, provenance, a software
bill of materials and a successful upgrade and rollback on each host.
