#!/usr/bin/env bash
# Development rehearsal. The disposable key tests the flow and carries no publisher identity.
set -euo pipefail
cd "$(dirname "$0")/../.."
scratch=$(mktemp -d)
trap 'rm -rf "$scratch"' EXIT
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "$scratch/key.pem" 2>"$scratch/key.log"
for target in macosArm64 linuxX64; do
    out="build/tests/$target/dom-cli"
    mkdir -p "$out"
    openssl pkey -in "$scratch/key.pem" -pubout -out "$out/rehearsal.pub"
    cp cli/dom/{check.py,live.py,online.py,qualify.py,shop-b.html,shop-b.json,shop-b-recipe.json} "$out/"
    for kind in companion embedded single; do
        stage="$scratch/$target-$kind"
        mkdir -p "$stage/notices"
        variant=$kind
        if [[ $kind == single ]]; then
            variant=embedded-public
            cp cli/dom/{shop-b.html,shop-b.json,shop-b-recipe.json,two_sessions.py} "$stage/"
            cp cli/dom/SINGLE.md "$stage/README.md"
            cp skills/skrape-cli/SKILL.md "$stage/"
        fi
        cp "cli/app/build/bin/$target/releaseExecutable/skrape-$variant.kexe" "$stage/skrape"
        chmod 755 "$stage/skrape"
        cp LICENSE cli/CLI-NOTICES.txt "$stage/"
        printf '\nkotlinx.coroutines by JetBrains\nhttps://github.com/Kotlin/kotlinx.coroutines\nKtor HTTP by JetBrains\nhttps://github.com/ktorio/ktor\n' >> "$stage/CLI-NOTICES.txt"
        cp -R "$(cat cli/app/build/konan.txt)/licenses" "$stage/kotlin-native-licenses"
        cp "cli/build/dom/payload/$target/"{*LICENSE,*NOTICES.txt} "$stage/notices/"
        cp html-parser/src/commonMain/resources/META-INF/skrapeit-html-parser/THIRD-PARTY-NOTICES.txt "$stage/THIRD-PARTY-NOTICES.txt"
        cp browser/dom/src/jvmMain/resources/it/skrape/dom/native.sb browser/dom/worker/c/lockdown.c "$stage/"
        if [[ $kind == companion ]]; then
            cp "cli/build/dom/payload/$target/skrape-worker" "$stage/"
            chmod 555 "$stage/skrape-worker"
        fi
        if [[ $target == macosArm64 ]]; then
            codesign --verify --strict "$stage/skrape"
            codesign --verify --strict "cli/build/dom/payload/$target/skrape-worker"
        fi
        archive="$out/skrape-$kind-$target.tar.gz"
        COPYFILE_DISABLE=1 tar -czf "$archive" -C "$stage" .
        openssl dgst -sha256 -sign "$scratch/key.pem" -out "$archive.sig" "$archive"
        openssl dgst -sha256 -verify "$out/rehearsal.pub" -signature "$archive.sig" "$archive"
        (cd "$out" && shasum -a 256 "skrape-$kind-$target.tar.gz" > "skrape-$kind-$target.sha256")
    done
done
