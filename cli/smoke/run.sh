#!/usr/bin/env bash
# Runs inside the Linux container or with the macOS sandbox command as arguments.
set -euo pipefail

# Test the shipped command inside the same isolation boundary as the fixed probe.
result=$(env -i HOME="$PWD/empty" XDG_CACHE_HOME="$PWD/empty" PATH=/nonexistent "$@" \
    ./skrape extract - --css 'main .now' --attr data-eur-cents --type uint --key price < offer.html)
[[ $result == *'"rows":[{"price":49900}]'* && $result == *'"exit":0}'* ]] || exit 1

saved=$(env -i HOME="$PWD/empty" PATH=/nonexistent "$@" ./skrape extract - --css 'main .now' \
    --attr data-eur-cents --type uint --key price --save empty/run --save-inputs < offer.html)
again=$(env -i HOME="$PWD/empty" PATH=/nonexistent "$@" ./skrape replay empty/run --offline)
[[ $saved == "$again" && $again == *'"id":"input/1/price/1"'* ]] || exit 1

# Exercise validation, comparison and a changed local fixture inside the same network denial.
printf '%s' '{"jobVersion":1,"id":"cases","sources":[{"id":"Shop","file":"page.html","recipe":"price.json"}]}' > empty/job.json
printf '%s' '{"recipeVersion":1,"selector":"main","expectRows":1,"fields":[{"key":"id","css":"","attr":"id","expect":"one"},{"key":"cents","css":"","expect":"one","type":"uint"}]}' > empty/price.json
printf '%s' '<main id="shop">100</main>' > empty/page.html
run_cli() {
    env -i HOME="$PWD/empty" PATH=/nonexistent ${isolation[@]+"${isolation[@]}"} ./skrape "$@"
}
isolation=("$@")
run_cli validate empty/job.json > /dev/null
run_cli run empty/job.json --save empty/first --save-inputs > /dev/null
run_cli test empty/job.json --against empty/first --key id > /dev/null
run_cli explain empty/first --source Shop > /dev/null
printf '%s' '<main id="shop">110</main>' > empty/page.html
failure=0
run_cli test empty/job.json --against empty/first --key id > /dev/null || failure=$?
[[ $failure == 3 ]] || exit 1
run_cli run empty/job.json --save empty/second --save-inputs > /dev/null
delta=$(run_cli diff empty/first empty/second --key id)
[[ $delta == *'"kind":"changed"'* && $delta == *'"changes":1'* ]] || exit 1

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
    [[ $status == 1 && $bytes -eq 0 ]] || exit 1
}

reject "$@" < /dev/null
{ printf '\377'; cat offer.html; } | reject "$@"
{ cat offer.html; head -c 65536 /dev/zero; } | reject "$@"
