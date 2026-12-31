#!/usr/bin/env bash
# Runs inside the Linux container or with the macOS sandbox command as arguments.
set -euo pipefail

# All checks use the shipped executable inside the same isolation boundary.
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

measure_offer() {
    env -i HOME="$PWD/empty" XDG_CACHE_HOME="$PWD/empty" PATH=/nonexistent "$@" ./measure
}

for sample in {1..21}; do
    measure_offer "$@" < offer.html
done

# Reject malformed UTF-8 and oversized input before exposing any row.
reject() {
    local output status=0
    output=$(run_cli extract - --css h1 2>/dev/null) || status=$?
    [[ $status == 4 && $output == *'"rows":[]'* && $output == *"\"code\":\"$1\""* ]] || exit 1
}
printf '\377' | reject ACQUISITION_FAILED
head -c 1048577 /dev/zero | reject LIMIT_REACHED
