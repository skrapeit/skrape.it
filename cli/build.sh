#!/usr/bin/env bash
# Build the one-file HTTP + DOM app. Never publish or install anything.
set -euo pipefail
cd "$(dirname "$0")/.."
if [[ $(uname -sm) != "Darwin arm64" ]]; then
    echo "The combined build needs an Apple Silicon Mac with Xcode. For Linux see cli/README.md." >&2
    exit 2
fi
if [[ $# == 0 ]]; then
    bash tools/verification/check-native-contracts.sh
elif [[ $# != 1 || $1 != --staged ]]; then
    echo "Usage: bash cli/build.sh [--staged]" >&2
    exit 2
fi
unset CLI_CANDIDATE
version=0.0.0-native-contracts
source cli/dom/link.sh
link_public_cli
bash cli/dom/package.sh --single
(cd build/tests/macosArm64/dom-cli && python3 -B check.py macosArm64 --single)
read -r built < cli/app/build/generated/buildInfo/identity.txt
printf 'Verified macOS executable: %s\nArchives: %s\n' \
    "$PWD/cli/build/linked/macosArm64/skrape-embedded-public.kexe" "$PWD/cli/build/packages/cli-v$built"
