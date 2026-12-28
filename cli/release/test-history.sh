#!/usr/bin/env bash
set -euo pipefail

root=$(git rev-parse --show-toplevel)
selector="$root/.github/scripts/library-base.sh"
release="$root/.github/workflows/release.yml"
snapshot="$root/.github/workflows/build.yml"
# Exercise the exact selection code used by both workflows and both increments.
for workflow in "$release" "$snapshot"; do
    grep -Fq 'bash .github/scripts/library-base.sh >> "$GITHUB_OUTPUT"' "$workflow"
    grep -Fq 'current-version: ${{ steps.previous_tag.outputs.tag }}' "$workflow"
done
grep -Fq 'fromTag: ${{ steps.previous_tag.outputs.tag }}' "$release"
[[ $(grep -Fc "if: steps.previous_tag.outputs.changed == 'true'" "$release") == 3 ]]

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
[[ $(bash "$selector") == $'tag=2.0.0-rc.2\nchanged=false' ]]
echo "lib-2" > library
git commit -qam 'fix: library'
git tag cli-v0.1.1
[[ $(bash "$selector") == $'tag=2.0.0-rc.2\nchanged=true' ]]
git tag v2.0.0
echo "lib-3" > library
git commit -qam 'feat: library'
git tag cli-v0.2.0
[[ $(bash "$selector") == $'tag=v2.0.0\nchanged=true' ]]
echo "Mixed tags and CLI-only ranges passed"
