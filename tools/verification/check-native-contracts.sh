#!/usr/bin/env bash
# Run on Apple Silicon. Publish to a private fixture repository, never a release repository.
set -euo pipefail
cd "$(dirname "$0")/../.."
version=0.0.0-native-contracts
repo="$PWD/build/native-contracts"
# Rehearse a complete local release, including the JVM artifact with its verified worker resources.
./gradlew -p browser/dom/worker bundleWorkers
tasks=(publishToMavenLocal)
tasks+=(":fetcher:async:internalDumpKotlinAbi" ":fetcher:async:detektDesktopMainSourceSet"
        ":fetcher:async:detektMacosArm64MainSourceSet" ":fetcher:async:detektLinuxMainSourceSet")
for module in fetcher:base browser browser:dom; do
  tasks+=(":${module}:macosArm64Test" ":${module}:internalDumpKotlinAbi"
          ":${module}:linkDebugTestLinuxX64" ":${module}:linkDebugTestLinuxArm64")
done
tasks+=(":browser:dom:detektDesktopMainSourceSet")
./gradlew -PnativeContracts=true -PmavenCentralPublishing=false "-PVERSION_NAME=$version" \
  "-Dmaven.repo.local=$repo" "${tasks[@]}"
for project in fetcher/base fetcher/async browser browser/dom; do
  dump="${project##*/}.klib.api"
  # Desktop DOM adds desktop-only declarations. Keep all existing signatures in the comparison.
  expected() {
    cat "$project/api/$dump"
    if [[ $project == browser/dom ]]; then cat tools/verification/dom-desktop.klib.api; fi
  }
  diff -u <(expected) \
    <(sed '2s/, linuxArm64, linuxX64, macosArm64//g; 3{/^\/\/ Alias: linux => \[linuxArm64, linuxX64\]$/d;}' \
      "$project/build/kotlin/abi/$dump")
done
./gradlew :verification:verifyNativeContracts
./gradlew -p examples/published-kmp -PnativeContracts=true \
  "-Dorg.gradle.jvmargs=-Xmx2g -Dfile.encoding=UTF-8" \
  "-PskrapeitVersion=$version" "-PskrapeitRepository=$repo" \
  :contracts:macosArm64Test :contracts:linkDebugTestLinuxX64 :contracts:linkDebugTestLinuxArm64 \
  :parser:macosArm64Test :parser:linkDebugTestLinuxX64 :parser:linkDebugTestLinuxArm64 \
  :http:installJvm :http:linkDebugExecutableMacosArm64 \
  :http:linkDebugExecutableLinuxX64 :http:linkDebugExecutableLinuxArm64

consumer=examples/published-kmp/http/build
mac="$consumer/bin/macosArm64/debugExecutable/http.kexe"
otool -L "$mac" examples/published-kmp/parser/build/bin/macosArm64/debugTest/test.kexe
python3 tools/verification/http-fixture.py java -cp "$consumer/jvm/*" it.skrape.consumer.MainKt
python3 tools/verification/http-fixture.py "$mac"

# Ship the matching policy sources and parser attribution with the private repository.
mkdir -p "$repo/support"
cp browser/dom/worker/c/lockdown.c browser/dom/src/jvmMain/resources/it/skrape/dom/native.sb \
    html-parser/src/commonMain/resources/META-INF/skrapeit-html-parser/THIRD-PARTY-NOTICES.txt "$repo/support/"
