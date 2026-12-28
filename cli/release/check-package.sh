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
[[ $(run_cli --version) == "skrape version $version" ]]
caps=$(run_cli capabilities --json)
[[ $caps == *'"network":false'* && $caps == *'"browser":false'* ]]
stdin=$(run_cli extract - --recipe empty/offer.json < page.html)
[[ $stdin == *'"rows":[{"variant":"NX1-256-BK","cents":49900}]'* ]]
run_cli validate empty/job.json > /dev/null
saved=$(run_cli run empty/job.json --save empty/baseline --save-inputs)
[[ $saved == *'"rows":[{"variant":"NX1-256-BK","cents":49900}]'* ]]
[[ $(run_cli replay empty/baseline --offline) == "$saved" ]]
evidence=$(run_cli explain empty/baseline --source shop)
[[ $evidence == *'"id":"shop/1/cents/1"'* ]]
run_cli test empty/job.json --against empty/baseline --key variant > /dev/null
[[ $(run_cli diff empty/baseline empty/baseline --key variant) == *'"changes":0'* ]]
printf '%s' '<main data-offer="NX1-256-BK"></main>' > empty/page.html
status=0
run_cli test empty/job.json --against empty/baseline --key variant > /dev/null || status=$?
[[ $status == 3 ]]
[[ $(run_cli replay empty/baseline --offline) == "$saved" ]]
echo "Packaged commands passed offline"
