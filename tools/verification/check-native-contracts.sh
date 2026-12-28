#!/usr/bin/env bash
# Run on Apple Silicon. Publish to a private fixture repository, never a release repository.
set -euo pipefail
cd "$(dirname "$0")/../.."
version=0.0.0-native-contracts
repo="$PWD/build/native-contracts"
tasks=()
for module in dsl html-parser fetcher:base fetcher:async browser browser:dom; do
  for publication in KotlinMultiplatform MacosArm64 LinuxX64 LinuxArm64; do
    tasks+=(":${module}:publish${publication}PublicationToMavenLocal")
  done
done
for module in dsl fetcher:base fetcher:async; do
  tasks+=(":${module}:publishJvmPublicationToMavenLocal")
done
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
  # Desktop DOM adds two explicit public types. Keep all existing signatures in the comparison.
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
