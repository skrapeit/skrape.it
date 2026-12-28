#!/usr/bin/env bash
set -euo pipefail

target=$1
tag=$2
artifacts=$3
commit=$(git rev-parse HEAD)
temp=$(mktemp -d)
trap 'rm -rf "$temp"' EXIT
base="skrape-$tag"
package() {
    python3 cli/release/package.py "$target" "$tag" "$commit" "$@"
}

if [[ ${4:-} == --downloaded ]]; then
    # Compare the downloaded payload with the exact build still on this runner.
    package "$artifacts" --verify "$temp/verified"
else
    package "$artifacts"
    # Prove the detached verification path using an ephemeral key only in rehearsal.
    openssl genrsa -out "$temp/test.key" 2048 2>/dev/null
    openssl rsa -in "$temp/test.key" -pubout -out "$temp/test.pub" 2>/dev/null
    manifest=$(find "$artifacts" -maxdepth 1 -name "$base-*.json" ! -name '*.cdx.json')
    openssl dgst -sha256 -sign "$temp/test.key" -out "$temp/test.sig" "$manifest"
    verify_signature() {
        openssl dgst -sha256 -verify "$temp/test.pub" -signature "$temp/test.sig" "$1"
    }
    verify_signature "$manifest"
    cp "$manifest" "$temp/changed"
    echo x >> "$temp/changed"
    if verify_signature "$temp/changed" >/dev/null 2>&1; then exit 1; fi
    cp -R "$artifacts" "$temp/bad"
    for archive in "$temp"/bad/*.tar.gz; do echo x >> "$archive"; done
    if package "$temp/bad" --verify "$temp/rejected" 2>/dev/null; then exit 1; fi
    cp -R "$artifacts" "$temp/wrong-inventory"
    for bom in "$temp"/wrong-inventory/*.cdx.json; do echo x >> "$bom"; done
    if package "$temp/wrong-inventory" --verify "$temp/untrusted" 2>/dev/null; then exit 1; fi
    package "$artifacts" --verify "$temp/verified"
fi

cp cli/release/check-package.sh "$temp/verified/check.sh"
cp cli/smoke/offline.sb "$temp/verified/"
cd -P "$temp/verified"
case "$(uname -sm)/$target" in
    "Darwin arm64/macosArm64")
        codesign --verify --strict skrape
        bash check.sh "${tag#cli-v}" /usr/bin/sandbox-exec -D "BINARY=$PWD/skrape" -D "METER=$PWD/skrape" \
            -D "PROBE=$PWD/skrape" -D "RUNS=$PWD/empty" -f offline.sb
        ;;
    "Linux x86_64/linuxX64")
        chmod 755 .
        docker run --rm --network=none --read-only --tmpfs /candidate/empty:rw,noexec,nosuid,nodev,size=2m,mode=1777 \
            --cap-drop=ALL --user=65534:65534 --security-opt=no-new-privileges -v "$PWD:/candidate:ro" -w /candidate \
            ubuntu:24.04@sha256:2cdbdced2e493da98397988c0b9d4da21e8d4e4294a9bda51ee17d2df95e246a \
            bash check.sh "${tag#cli-v}"
        ;;
    *) echo "Unsupported qualification host" >&2; exit 1 ;;
esac
