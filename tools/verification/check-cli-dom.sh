#!/usr/bin/env bash
# Run after the Native rehearsal on Apple Silicon. Do not select or publish a release.
set -euo pipefail
cd "$(dirname "$0")/../.."
version=${1:?Pass the staged Native rehearsal version}
[[ "$version" = 0.0.0-native-contracts ]] || { echo "Expected the local Native rehearsal version" >&2; exit 1; }
artifact=skrapeit-browser-dom-jvm
python3 cli/dom/images.py "build/native-contracts/it/skrape/$artifact/$version/$artifact-$version.jar"
link_cli() {
    local variant=$1 target
    shift
    ./gradlew --max-workers=3 -p cli "-PskrapeitVersion=$version" \
        "-PskrapeitRepository=$PWD/build/native-contracts" "$@" \
        :app:linkReleaseExecutableMacosArm64 :app:linkReleaseExecutableLinuxX64
    # A cache hit replaces the entire releaseExecutable directory on the next link.
    for target in macosArm64 linuxX64; do
        mkdir -p "cli/build/linked/$target"
        cp "cli/app/build/bin/$target/releaseExecutable/skrape-$variant.kexe" "cli/build/linked/$target/"
    done
}
link_cli companion -PcliDom=companion
link_cli embedded -PcliDom=embedded
# Only the public resolver can enter the combined distribution. Keep its exact release link for CI.
link_cli embedded-public -PcliDom=embedded -PcliHttp=public
bash cli/dom/package.sh
(cd build/tests/macosArm64/dom-cli && python3 check.py macosArm64)

# The loopback resolver is confined to this unarchived test executable.
link_cli embedded-fixture -PcliDom=embedded -PcliHttp=fixture
for target in macosArm64 linuxX64; do
    dir="build/tests/$target/dom-online"
    mkdir -p "$dir"
    cp "cli/build/linked/$target/skrape-embedded-public.kexe" "$dir/skrape-public"
    cp "cli/build/linked/$target/skrape-embedded-fixture.kexe" "$dir/skrape-fixture"
    cp cli/dom/{online.py,jobs.py,live.py,shop-b.html,shop-b.json,shop-b-recipe.json} "$dir/"
    cp -R cli/examples/four-shops/fixtures cli/examples/four-shops/policy.py "$dir/"
done
cd build/tests/macosArm64/dom-online
python3 online.py ./skrape-fixture ./skrape-public
python3 -B jobs.py ./skrape-fixture
python3 -B live.py ./skrape-fixture
