#!/usr/bin/env bash
set -euo pipefail

if [[ "$GITHUB_REF" != refs/heads/master || "$GITHUB_SHA" != "$(git rev-parse HEAD)" ||
      "$CANDIDATE_COMMIT" != "$GITHUB_SHA" || "$CANDIDATE_VERSION" == *-SNAPSHOT ||
      ! "$CANDIDATE_VERSION" =~ ^[0-9]+[.][0-9]+[.][0-9]+(-[0-9A-Za-z]+([.-][0-9A-Za-z]+)*)?$ ]]; then
  echo "Expected an exact release version and the full SHA of the checked-out master commit." >&2
  exit 1
fi
echo "Verified it.skrape:skrapeit:$CANDIDATE_VERSION at $GITHUB_SHA" >> "$GITHUB_STEP_SUMMARY"
