#!/usr/bin/env bash
# Release tags point to master commits. A CLI tag is never a library version.
set -euo pipefail

tags=$(git tag --merged HEAD --list)
matches=()
while IFS= read -r tag; do
    if [[ $tag =~ ^v?[0-9]+\.[0-9]+\.[0-9]+(-[0-9A-Za-z]+([.-][0-9A-Za-z]+)*)?$ ]]; then
        matches+=(--match "$tag")
    fi
done <<< "$tags"
if [[ ${#matches[@]} == 0 ]]; then
    echo "Missing library tag. A complete repository history is required." >&2
    exit 1
fi
previous=$(git describe --tags --first-parent --abbrev=0 "${matches[@]}" HEAD)
echo "tag=$previous"
# Skip increments for a range whose net changes are entirely CLI-specific.
if git diff --quiet "$previous" HEAD -- . ':(exclude)cli/**' ':(exclude)skills/skrape-cli/**' \
        ':(exclude).github/workflows/cli-*.yml' ':(exclude)docs/cli/**'; then
    echo "changed=false"
else
    status=$?
    [[ $status == 1 ]] || exit "$status"
    echo "changed=true"
fi
