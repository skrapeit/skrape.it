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
# Only the public resolver can enter the combined distribution. Keep its exact release link for CI.
./gradlew --max-workers=3 -p cli "-PskrapeitVersion=$version" \
    "-PskrapeitRepository=$PWD/build/native-contracts" -PcliDom=embedded -PcliHttp=public \
    :app:linkReleaseExecutableMacosArm64 :app:linkReleaseExecutableLinuxX64
bash cli/dom/package.sh
(cd build/tests/macosArm64/dom-cli && python3 check.py macosArm64)

# The loopback resolver is confined to this unarchived test executable.
./gradlew --max-workers=3 -p cli "-PskrapeitVersion=$version" \
    "-PskrapeitRepository=$PWD/build/native-contracts" -PcliDom=embedded -PcliHttp=fixture \
    :app:linkDebugExecutableMacosArm64 :app:linkDebugExecutableLinuxX64
for target in macosArm64 linuxX64; do
    dir="build/tests/$target/dom-online"
    mkdir -p "$dir"
    cp "cli/app/build/bin/$target/releaseExecutable/skrape-embedded-public.kexe" "$dir/skrape-public"
    cp "cli/app/build/bin/$target/debugExecutable/skrape-embedded-fixture.kexe" "$dir/skrape-fixture"
    cp cli/dom/{online.py,jobs.py,live.py,shop-b.html,shop-b.json,shop-b-recipe.json} "$dir/"
    cp -R cli/examples/four-shops/fixtures cli/examples/four-shops/policy.py "$dir/"
done
cd build/tests/macosArm64/dom-online
python3 online.py ./skrape-fixture ./skrape-public
python3 -B jobs.py ./skrape-fixture
python3 -B live.py ./skrape-fixture
