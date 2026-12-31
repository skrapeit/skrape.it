#!/usr/bin/env bash
# Only public material is used here. Check the files as a Maven consumer receives them.
set -euo pipefail

repo=${1:?Pass the staged Maven repository}
[[ "$SIGNER" =~ ^[[:xdigit:]]{40}$ ]] || { echo "Expected a primary OpenPGP fingerprint." >&2; exit 1; }
export GNUPGHOME
GNUPGHOME=$(mktemp -d "$RUNNER_TEMP/verify.XXXXXXXX")
key="$GNUPGHOME/public.asc"
if [[ $# == 2 ]]; then
  # Offline rehearsal with a disposable public key. The fingerprint check still applies.
  key=$2
else
  curl -fsS --max-time 30 "https://keyserver.ubuntu.com/pks/lookup?op=get&search=0x$SIGNER" -o "$key" ||
    curl -fsS --max-time 30 "https://keys.openpgp.org/vks/v1/by-fingerprint/$SIGNER" -o "$key"
fi
gpg --batch --quiet --import "$key"

count=0
shopt -s dotglob
for file in "$repo"/it/skrape/*/"$RELEASE_VERSION"/*; do
  case "$file" in *.asc) continue ;; esac
  if ! gpg --batch --quiet --assert-signer "$SIGNER" --verify "$file.asc" "$file" 2>"$GNUPGHOME/result"; then
    echo "Cannot verify $file with the published signing key." >&2
    echo "Check the primary fingerprint and that the selected key has signing capability." >&2
    cat "$GNUPGHOME/result" >&2
    exit 1
  fi
  count=$((count + 1))
done
test "$count" -gt 0
echo "Verified $count signatures for $RELEASE_VERSION against $SIGNER." >> "$GITHUB_STEP_SUMMARY"
