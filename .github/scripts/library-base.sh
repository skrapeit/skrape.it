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
library=(. ':(exclude)cli/**' ':(exclude)skills/skrape-cli/**' ':(exclude)tools/verification/check-cli-*.sh'
         ':(exclude)tools/verification/check-native-contracts.sh' ':(exclude).github/workflows/native-contracts.yml'
         ':(exclude)README.md' ':(exclude)docs/2.0/*.md'
         ':(exclude).github/workflows/cli-*.yml' ':(exclude)docs/cli/**' ':(exclude)tools/cli-evaluation/**')
# Snapshots care about this push. A release cares about the entire range since the tag.
base=${PUSH_BEFORE:-$previous}
paths=("${library[@]}")
if [[ -n ${PUSH_BEFORE:-} ]]; then
    # Release packaging and manual signing checks run CI but change no snapshot artifacts.
    paths+=(':(exclude).github/scripts/library-base.sh' ':(exclude)CONTRIBUTE.md'
            ':(exclude).github/scripts/central_bundle.py' ':(exclude).github/scripts/test_central_bundle.py'
            ':(exclude).github/workflows/check-signing.yml')
fi
if git diff --quiet "$base" HEAD -- "${paths[@]}"; then
    echo "changed=false"
else
    status=$?
    [[ $status == 1 ]] || exit "$status"
    echo "changed=true"
fi

# Give the conventional-commit action only library subjects. Keep multiline
# breaking notes meaningful without treating other body lines as new commits.
if [[ ${1:-} == --subjects ]]; then
    git log --no-merges -z --format=%B "$previous..HEAD" -- "${library[@]}" | python3 -c '
import re
import sys
from uuid import uuid4

delimiter = uuid4().hex
print("subjects<<" + delimiter)
for message in sys.stdin.read().split("\0"):
    lines = message.splitlines()
    if not lines:
        continue
    if any(re.match("^BREAKING[ -]CHANGE: ", line) for line in lines[1:]):
        print("feat!: breaking library change")
    else:
        print(lines[0])
print(delimiter)'
fi
