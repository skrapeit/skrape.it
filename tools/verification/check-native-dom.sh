#!/usr/bin/env bash
# Requires the local publications from check-native-contracts.sh on Apple Silicon.
set -euo pipefail
cd "$(dirname "$0")/../.."
./gradlew -p browser/dom/worker bundleWorkers
./gradlew -p examples/published-kmp -PnativeContracts=true -PskrapeitVersion=0.0.0-native-contracts \
  "-PskrapeitRepository=$PWD/build/native-contracts" :contracts:linkDebugExecutableMacosArm64 \
  :contracts:linkDebugExecutableLinuxX64 :contracts:linkDebugExecutableLinuxArm64

sample=examples/published-kmp/contracts
workers=browser/dom/worker/build/bundle/it/skrape/dom
for target in macosArm64 linuxX64 linuxArm64; do
  dir=build/tests/$target/dom-worker
  mkdir -p "$dir"
  cp "$sample/build/bin/$target/debugExecutable/offline.kexe" "$dir/offline"
  cp "$workers/$target" "$workers/SHA256SUMS" "$sample/fixtures/reply.c" "$sample/check-worker.sh" "$dir"
done
cd build/tests/macosArm64/dom-worker
bash check-worker.sh macosArm64
