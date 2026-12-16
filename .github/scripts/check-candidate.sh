#!/usr/bin/env bash
set -euo pipefail

if [[ "$GITHUB_REF" != refs/heads/master || "$GITHUB_SHA" != "$(git rev-parse HEAD)" ||
      "$CANDIDATE_COMMIT" != "$GITHUB_SHA" || "$CANDIDATE_VERSION" != 2.0.0-rc.2 ]]; then
  echo "Expected 2.0.0-rc.2 and the full SHA of the checked-out master commit." >&2
  exit 1
fi
echo "Verified it.skrape:skrapeit:$CANDIDATE_VERSION at $GITHUB_SHA" >> "$GITHUB_STEP_SUMMARY"
