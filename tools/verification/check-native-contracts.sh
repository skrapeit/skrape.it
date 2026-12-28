#!/usr/bin/env bash
# Run on Apple Silicon. Publish to a private fixture repository, never a release repository.
set -euo pipefail
cd "$(dirname "$0")/../.."
version=0.0.0-native-contracts
repo="$PWD/build/native-contracts"
tasks=()
for module in dsl html-parser fetcher:base browser browser:dom; do
  for publication in KotlinMultiplatform MacosArm64 LinuxX64 LinuxArm64; do
    tasks+=(":${module}:publish${publication}PublicationToMavenLocal")
  done
done
for module in fetcher:base browser browser:dom; do
  tasks+=(":${module}:macosArm64Test" ":${module}:internalDumpKotlinAbi"
          ":${module}:linkDebugTestLinuxX64" ":${module}:linkDebugTestLinuxArm64")
done
tasks+=(":browser:dom:detektDesktopMainSourceSet")
./gradlew -PnativeContracts=true -PmavenCentralPublishing=false "-PVERSION_NAME=$version" \
  "-Dmaven.repo.local=$repo" "${tasks[@]}"
for project in fetcher/base browser browser/dom; do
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
  "-PskrapeitVersion=$version" "-PskrapeitRepository=$repo" \
  :contracts:macosArm64Test :contracts:linkDebugTestLinuxX64 :contracts:linkDebugTestLinuxArm64
