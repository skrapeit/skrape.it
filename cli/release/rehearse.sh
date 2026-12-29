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

if [[ $# == 4 ]]; then
    # Compare the downloaded payload with the exact build still on this runner.
    diff -qr "$4" "$artifacts"
    package "$artifacts" --verify "$temp/verified"
else
    oversized="cli-v1.2.$(printf '%061d' 1 | tr 0 1)"
    if python3 cli/release/package.py "$target" "$oversized" "$commit" "$temp/oversized" 2>/dev/null; then exit 1; fi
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
    for suffix in tar.gz cdx.json; do
        cp -R "$artifacts" "$temp/bad-$suffix"
        for file in "$temp/bad-$suffix/"*."$suffix"; do echo x >> "$file"; done
        if package "$temp/bad-$suffix" --verify "$temp/rejected-$suffix" 2>/dev/null; then exit 1; fi
    done
    package "$artifacts" --verify "$temp/verified"
fi

cp cli/release/check-package.sh "$temp/verified/check.sh"
cp cli/smoke/offline.sb "$temp/verified/"
cd -P "$temp/verified"
case "$(uname -sm)/$target" in
    "Darwin arm64/macosArm64")
        codesign --verify --strict skrape
        sandbox=(/usr/bin/sandbox-exec -D "BINARY=$PWD/skrape" -D "METER=$PWD/skrape"
            -D "PROBE=$PWD/skrape" -D "RUNS=$PWD/empty" -f offline.sb)
        if bash check.sh wrong-version "${sandbox[@]}" 2>"$temp/wrong-version.log"; then
            echo "Package harness accepted an incorrect CLI version" >&2
            exit 1
        fi
        grep -Fxq 'Unexpected CLI version' "$temp/wrong-version.log"
        bash check.sh "${tag#cli-v}" "${sandbox[@]}"
        ;;
    "Linux x86_64/linuxX64")
        # Docker cannot create a nested tmpfs mount point inside a read-only bind.
        mkdir empty
        chmod 755 .
        docker run --rm --network=none --read-only --tmpfs /candidate/empty:rw,noexec,nosuid,nodev,size=2m,mode=1777 \
            --cap-drop=ALL --user=65534:65534 --security-opt=no-new-privileges -v "$PWD:/candidate:ro" -w /candidate \
            ubuntu:24.04@sha256:2cdbdced2e493da98397988c0b9d4da21e8d4e4294a9bda51ee17d2df95e246a \
            bash check.sh "${tag#cli-v}"
        ;;
    *) echo "Unsupported qualification host" >&2; exit 1 ;;
esac
