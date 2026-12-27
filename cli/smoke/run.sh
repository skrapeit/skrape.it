#!/usr/bin/env bash
# Runs inside the Linux container or with the macOS sandbox command as arguments.
set -euo pipefail

probe() {
    env -i HOME="$PWD/empty" XDG_CACHE_HOME="$PWD/empty" PATH=/nonexistent "$@" ./measure
}

for sample in {1..21}; do
    cat offer.html | probe "$@"
done

# This fixed probe exits 1 with no output on invalid input.
reject() {
    local output status=0
    output=$(probe "$@") || status=$?
    [[ $status == 1 && -z $output ]]
}

reject "$@" < /dev/null
{ printf '\377'; cat offer.html; } | reject "$@"
{ cat offer.html; head -c 65536 /dev/zero; } | reject "$@"
