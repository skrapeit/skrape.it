#!/usr/bin/env bash
# Runs inside the Linux container or with the macOS sandbox command as arguments.
set -euo pipefail

# Test the shipped command inside the same isolation boundary as the fixed probe.
result=$(env -i HOME="$PWD/empty" XDG_CACHE_HOME="$PWD/empty" PATH=/nonexistent "$@" \
    ./skrape extract - --css 'main .now' --attr data-eur-cents --type uint --key price < offer.html)
[[ $result == *'"rows":[{"price":49900}]'* && $result == *'"exit":0}'* ]]

saved=$(env -i HOME="$PWD/empty" PATH=/nonexistent "$@" ./skrape extract - --css 'main .now' \
    --attr data-eur-cents --type uint --key price --save empty/run --save-inputs < offer.html)
again=$(env -i HOME="$PWD/empty" PATH=/nonexistent "$@" ./skrape replay empty/run --offline)
[[ $saved == "$again" && $again == *'"id":"input/1/price/1"'* ]]

probe() {
    env -i HOME="$PWD/empty" XDG_CACHE_HOME="$PWD/empty" PATH=/nonexistent "$@" ./measure
}

for sample in {1..21}; do
    cat offer.html | probe "$@"
done

# This fixed probe exits 1 with no output on invalid input.
reject() {
    local bytes status=0
    bytes=$(probe "$@" | wc -c) || status=$?
    [[ $status == 1 && $bytes -eq 0 ]]
}

reject "$@" < /dev/null
{ printf '\377'; cat offer.html; } | reject "$@"
{ cat offer.html; head -c 65536 /dev/zero; } | reject "$@"
