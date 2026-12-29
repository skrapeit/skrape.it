#!/usr/bin/env bash
# Run in a new directory containing only the verified payload and this harness.
set -euo pipefail

version=$1
shift
mkdir -p empty
cp job.json offer.json page.html empty/
isolation=("$@")
run_cli() {
    env -i HOME="$PWD/empty" PATH=/nonexistent ${isolation[@]+"${isolation[@]}"} ./skrape "$@"
}
# A bare [[ ... ]] can fail without stopping macOS Bash 3.2 under set -e.
actual=$(run_cli --version)
if [[ $actual != "skrape version $version" ]]; then
    echo "Unexpected CLI version" >&2
    exit 1
fi
caps=$(run_cli capabilities --json)
[[ $caps == *'"network":false'* && $caps == *'"browser":false'* ]] || exit 1
offer='"rows":[{"variant":"NX1-256-BK","cents":49900}]'
stdin=$(run_cli extract - --recipe empty/offer.json < page.html)
[[ $stdin == *"$offer"* ]] || exit 1
run_cli validate empty/job.json > /dev/null
saved=$(run_cli run empty/job.json --save empty/baseline --save-inputs)
[[ $saved == *"$offer"* ]] || exit 1
verify_replay() {
    local replayed
    replayed=$(run_cli replay empty/baseline --offline)
    [[ $replayed == "$saved" ]] || exit 1
}
verify_replay
evidence=$(run_cli explain empty/baseline --source shop)
[[ $evidence == *'"id":"shop/1/cents/1"'* ]] || exit 1
run_cli test empty/job.json --against empty/baseline --key variant > /dev/null
delta=$(run_cli diff empty/baseline empty/baseline --key variant)
[[ $delta == *'"changes":0'* ]] || exit 1
printf '%s' '<main data-offer="NX1-256-BK"></main>' > empty/page.html
status=0
run_cli test empty/job.json --against empty/baseline --key variant > /dev/null || status=$?
[[ $status == 3 ]] || exit 1
verify_replay
echo "Packaged commands passed offline"
