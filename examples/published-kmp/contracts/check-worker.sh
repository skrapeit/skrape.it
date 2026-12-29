#!/usr/bin/env bash
# Run in a directory with the matching staged consumer, renderer, SHA256SUMS and reply.c.
set -euo pipefail
target=$1
digest=$(awk -v target="$target" '$2 == target {print $1}' SHA256SUMS)
test "${#digest}" = 64
chmod +x offline "$target"

# No acknowledgement or page input if mandatory isolation is unavailable.
# macOS starts without a sandbox. Linux cannot install the required CPU budget.
status=0
(
  if [[ $target == linux* ]]; then ulimit -t 4; fi
  exec "./$target" --session </dev/null
) > startup.bin || status=$?
test "$status" = 71
test ! -s startup.bin

compiler=(cc)
if [[ $target == macosArm64 ]]; then compiler=(xcrun --sdk macosx clang); fi
for mode in incompatible malformed stall pause_after_input; do
  "${compiler[@]}" "-D$mode" reply.c -o "$mode"
done
./offline "$target" "$digest" .
