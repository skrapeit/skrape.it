#!/usr/bin/env bash
# Run after the Native rehearsal on Apple Silicon. Do not select or publish a release.
set -euo pipefail
cd "$(dirname "$0")/../.."
version=${1:?Pass the staged Native rehearsal version}
[[ "$version" = 0.0.0-native-contracts ]] || { echo "Expected the local Native rehearsal version" >&2; exit 1; }
artifact=skrapeit-browser-dom-jvm
python3 cli/dom/images.py "build/native-contracts/it/skrape/$artifact/$version/$artifact-$version.jar"
for kind in companion embedded; do
    ./gradlew --max-workers=3 -p cli "-PskrapeitVersion=$version" \
        "-PskrapeitRepository=$PWD/build/native-contracts" "-PcliDom=$kind" \
        :app:linkReleaseExecutableMacosArm64 :app:linkReleaseExecutableLinuxX64
done
bash cli/dom/package.sh
cd build/tests/macosArm64/dom-cli
python3 check.py macosArm64
