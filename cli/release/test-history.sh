#!/usr/bin/env bash
set -euo pipefail

root=$(git rev-parse --show-toplevel)
selector="$root/.github/scripts/library-base.sh"
release="$root/.github/workflows/release.yml"
snapshot="$root/.github/workflows/build.yml"
# Exercise the exact selection code used by both workflows and both increments.
for workflow in "$release" "$snapshot"; do
    grep -Fq 'bash .github/scripts/library-base.sh' "$workflow"
    grep -Fq 'current-version: ${{ steps.previous_tag.outputs.tag }}' "$workflow"
done
grep -Fq 'fromTag: ${{ steps.previous_tag.outputs.tag }}' "$release"
grep -Fq 'branch: ${{ steps.previous_tag.outputs.tag }}' "$release"
grep -Fq 'additionalCommits: ${{ steps.previous_tag.outputs.subjects }}' "$release"
test "$(grep -Fc "if: steps.previous_tag.outputs.changed == 'true'" "$release")" = 3

# macOS Bash 3.2 can continue after a bare failed [[ ... ]] under set -e.
expect_selection() {
    local actual
    actual=$(PUSH_BEFORE=${3:-} bash "$selector")
    if [[ $actual != "tag=$1"$'\n'"changed=$2" ]]; then
        printf 'Expected tag %s and changed=%s, got %s\n' "$1" "$2" "$actual" >&2
        exit 1
    fi
}

temp=$(mktemp -d)
trap 'rm -rf "$temp"' EXIT
name=$(git config user.name || git log -1 --format=%an)
email=$(git config user.email || git log -1 --format=%ae)
export GIT_AUTHOR_NAME="$name" GIT_COMMITTER_NAME="$name"
export GIT_AUTHOR_EMAIL="$email" GIT_COMMITTER_EMAIL="$email"
cd "$temp"
git init -q
mkdir -p cli skills/skrape-cli
echo "lib" > library
git add library
git commit -qm 'First library version'
if bash "$selector" 2>/dev/null; then exit 1; fi
git tag 2.0.0-rc.2
echo "offline" > cli/app
echo "extract" > skills/skrape-cli/SKILL.md
git add cli skills
git commit -qm 'feat(cli): preview'
git tag -a cli-v0.1.0 -m 'Local preview'
expect_selection 2.0.0-rc.2 false
echo "lib-2" > library
git commit -qam 'fix: library'
git tag cli-v0.1.1
expect_selection 2.0.0-rc.2 true
subjects=$(bash "$selector" --subjects)
grep -Fxq 'fix: library' <<< "$subjects"
if grep -q 'feat(cli)' <<< "$subjects"; then exit 1; fi
git tag v2.0.0
mkdir -p tools/verification
echo "cli" > tools/verification/check-cli-dom.sh
git add tools
git commit -qm 'feat(cli): verification'
expect_selection v2.0.0 false
echo "lib-3" > library
git commit -qam 'fix: library' -m 'BREAKING CHANGE: remove an old format'
git tag cli-v0.2.0
expect_selection v2.0.0 true
grep -Fxq 'feat!: breaking library change' <<< "$(bash "$selector" --subjects)"
echo "http" > tools/verification/check-cli-http.sh
git add tools
git commit -qm 'feat(cli): verification'
expect_selection v2.0.0 false HEAD^
git tag v2.0.1
mkdir -p tools/cli-evaluation
echo "study" > tools/cli-evaluation/study.py
git add tools
git commit -qm 'feat(cli): score the study'
expect_selection v2.0.1 false
expect_selection v2.0.1 false HEAD^
subjects=$(bash "$selector" --subjects)
if grep -q 'score the study' <<< "$subjects"; then exit 1; fi
mkdir -p .github/scripts .github/workflows
echo "native" > .github/workflows/native-contracts.yml
echo "stage" > tools/verification/check-native-contracts.sh
echo "guide" > README.md
mkdir -p docs/2.0
echo "guide" > docs/2.0/architecture.md
git add .github README.md docs tools/verification/check-native-contracts.sh
git commit -qm 'Review the combined CLI package'
expect_selection v2.0.1 false
expect_selection v2.0.1 false HEAD^
echo "filters" > .github/scripts/library-base.sh
git add .github
git commit -qm 'Keep the CLI out of snapshot selection'
expect_selection v2.0.1 false HEAD^
touch CONTRIBUTE.md .github/scripts/{central_bundle,test_central_bundle}.py .github/workflows/check-signing.yml
git add CONTRIBUTE.md .github
git commit -qm 'Change only Central archive packaging and the signing check'
expect_selection v2.0.1 false HEAD^
echo "publish" > .github/workflows/build.yml
git add .github
git commit -qm 'Change the library publishing job'
expect_selection v2.0.1 true HEAD^
echo "lib-4" > library
echo "new score" > tools/cli-evaluation/study.py
git commit -qam 'fix: library with CLI changes'
expect_selection v2.0.1 true HEAD^
grep -Fxq 'fix: library with CLI changes' <<< "$(bash "$selector" --subjects)"
echo "Mixed tags and CLI-only ranges passed"
