#!/usr/bin/env bash
# Development rehearsal. The disposable key tests the flow and carries no publisher identity.
set -euo pipefail
cd "$(dirname "$0")/../.."
scratch=$(mktemp -d)
trap 'rm -rf "$scratch"' EXIT
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "$scratch/key.pem" 2>"$scratch/key.log"
layouts=(single)
if [[ ${1:-} != --single ]]; then layouts=(single companion embedded); fi
read -r built < cli/app/build/generated/buildInfo/identity.txt
tag=cli-v${CLI_CANDIDATE:-$built}
source_id=local
if [[ -n ${CLI_CANDIDATE:-} ]]; then source_id=$(git rev-parse HEAD); fi
for target in macosArm64 linuxX64; do
    out="build/tests/$target/dom-cli"
    mkdir -p "$out"
    openssl pkey -in "$scratch/key.pem" -pubout -out "$out/rehearsal.pub"
    cp cli/dom/{check.py,live.py,online.py,qualify.py,shop-b.html,shop-b.json,shop-b-recipe.json} "$out/"
    for kind in "${layouts[@]}"; do
        stage="$scratch/$target-$kind"
        archive="$out/skrape-$kind-$target.tar.gz"
        if [[ $kind == single ]]; then
            assets="$scratch/$target"
            package=(python3 -B cli/release/package.py "$target" "$tag" "$source_id" "$assets" --combined)
            "${package[@]}"
            "${package[@]}" --verify "$stage"
            cp "$assets"/*.tar.gz "$archive"
            platform=macos-arm64
            if [[ $target == linuxX64 ]]; then platform=linux-x64; fi
            cp "$assets/skrape-$tag-$platform.json" "$out/manifest.json"
            mkdir -p "cli/build/packages/$tag"
            cp "$assets"/* "cli/build/packages/$tag/"
        else
            mkdir -p "$stage"
            shared="$scratch/$target-single"
            cp -R "$shared"/{notices,kotlin-native-licenses,LICENSE,CLI-NOTICES.txt,THIRD-PARTY-NOTICES.txt,native.sb,lockdown.c} "$stage/"
            cp "cli/build/linked/$target/skrape-$kind.kexe" "$stage/skrape"
            chmod 755 "$stage/skrape"
            if [[ $kind == companion ]]; then
                cp "cli/build/dom/payload/$target/skrape-worker" "$stage/"
                chmod 555 "$stage/skrape-worker"
            fi
            COPYFILE_DISABLE=1 tar -czf "$archive" -C "$stage" .
        fi
        if [[ $target == macosArm64 ]]; then
            codesign --verify --strict "$stage/skrape"
            codesign --verify --strict "cli/build/dom/payload/$target/skrape-worker"
        fi
        openssl dgst -sha256 -sign "$scratch/key.pem" -out "$archive.sig" "$archive"
        openssl dgst -sha256 -verify "$out/rehearsal.pub" -signature "$archive.sig" "$archive"
        (cd "$out" && shasum -a 256 "skrape-$kind-$target.tar.gz" > "skrape-$kind-$target.sha256")
    done
done
