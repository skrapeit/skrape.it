#!/usr/bin/env bash
# Run after the Native rehearsal on Apple Silicon. Do not select or publish a release.
set -euo pipefail
cd "$(dirname "$0")/../.."
version=${1:?Pass the staged Native rehearsal version}
[[ "$version" = 0.0.0-native-contracts ]] || { echo "Expected the local Native rehearsal version" >&2; exit 1; }
source cli/dom/link.sh
link_cli companion -PcliDom=companion
link_cli embedded -PcliDom=embedded
# Only the public resolver can enter the combined distribution. Keep its exact release link for CI.
link_public_cli
bash cli/dom/package.sh
(
    cd build/tests/macosArm64/dom-cli
    if [[ ${CLI_QUALIFY:-} == true ]]; then
        python3 -B check.py macosArm64 --qualify
    else
        python3 -B check.py macosArm64
    fi
)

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
