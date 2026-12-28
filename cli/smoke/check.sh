#!/usr/bin/env bash
set -euo pipefail
export LC_ALL=C

# Keep the executable away from the build outputs, caches and working tree.
dir=$(mktemp -d)
trap 'rm -rf "$dir"' EXIT
cp "$1" "$dir/skrape"
cp "$2" "$dir/probe"
cp "$(dirname "$0")"/{measure.c,offer.html,offline.sb,run.sh} "$dir"
cd -P "$dir"
chmod 755 skrape probe
mkdir empty

file skrape probe
wc -c skrape probe offer.html
shasum -a 256 skrape probe offer.html

case "$(uname -sm)" in
    "Darwin arm64")
        xcrun --sdk macosx clang -Wall -Wextra -Werror -O2 measure.c -o measure
        sw_vers
        otool -L skrape probe
        xcrun vtool -show-build skrape
        bash run.sh /usr/bin/sandbox-exec -D "BINARY=$PWD/skrape" -D "METER=$PWD/measure" \
            -D "PROBE=$PWD/probe" -D "RUNS=$PWD/empty" -f offline.sb > samples
        ;;
    "Linux x86_64")
        cc -Wall -Wextra -Werror -O2 measure.c -o measure
        chmod 755 .
        readelf -d skrape probe | grep NEEDED
        readelf --version-info skrape | grep -oE 'GLIBC_[0-9.]+' | sort -Vu
        docker run --rm --network=none --read-only --tmpfs /probe/empty:rw,noexec,nosuid,nodev,size=2m,mode=1777 --cap-drop=ALL --user=65534:65534 \
            --security-opt=no-new-privileges -v "$PWD:/probe:ro" -w /probe \
            ubuntu:24.04@sha256:2cdbdced2e493da98397988c0b9d4da21e8d4e4294a9bda51ee17d2df95e246a \
            bash -c 'cat /etc/os-release >&2; getconf GNU_LIBC_VERSION >&2; exec bash run.sh' > samples
        ;;
    *) echo "Unsupported smoke host" >&2; exit 1 ;;
esac

# Strictly alternate the UTF-8 fixture's expected value and the meter's report.
awk '
    NR % 2 { if ($0 !~ /^49900$/) exit 1; next }
    !/^[0-9]+[.][0-9]+ [0-9]+$/ || $2 <= 0 { exit 1 }
    NR == 2 { printf "First process %.3f ms\n", $1 }
    $2 > peak { peak = $2 }
    END {
        if (NR != 42) exit 1
        printf "Peak RSS %d KiB across 21 processes\n", peak
    }
' samples
awk 'NR > 2 && NR % 2 == 0 { print $1 }' samples | sort -n | awk '
    NR == 10 { printf "Warm p50 %.3f ms ", $1 }
    NR == 19 { printf "p95 %.3f ms (20 processes)\n", $1 }
'
