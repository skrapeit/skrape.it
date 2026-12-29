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
(cd build/tests/macosArm64/dom-cli && python3 check.py macosArm64)

# Keep the fixture resolver out of the public binary. These variants are never packaged for release.
for grant in public fixture; do
    ./gradlew --max-workers=3 -p cli "-PskrapeitVersion=$version" \
        "-PskrapeitRepository=$PWD/build/native-contracts" -PcliDom=embedded "-PcliHttp=$grant" \
        :app:linkDebugExecutableMacosArm64 :app:linkDebugExecutableLinuxX64
    for target in macosArm64 linuxX64; do
        dir="build/tests/$target/dom-online"
        mkdir -p "$dir"
        cp "cli/app/build/bin/$target/debugExecutable/skrape-embedded-$grant.kexe" "$dir/skrape-$grant"
        cp cli/dom/{online.py,jobs.py,live.py,shop-b.html,shop-b.json,shop-b-recipe.json} "$dir/"
        cp -R cli/examples/four-shops/fixtures cli/examples/four-shops/policy.py "$dir/"
    done
done
cd build/tests/macosArm64/dom-online
python3 online.py ./skrape-fixture ./skrape-public
python3 -B jobs.py ./skrape-fixture
python3 -B live.py ./skrape-fixture
