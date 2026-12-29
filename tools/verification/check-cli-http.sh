#!/usr/bin/env bash
# Run after check-native-contracts.sh on Apple Silicon. Keep the fixture-only grant out of skrape-public.
set -euo pipefail
cd "$(dirname "$0")/../.."
version=${1:?Pass the staged Native rehearsal version}
[[ "$version" = 0.0.0-native-contracts ]] || { echo "Expected the local Native rehearsal version" >&2; exit 1; }
for kind in public fixture; do
  ./gradlew -p cli --max-workers=3 "-PskrapeitVersion=$version" \
    "-PskrapeitRepository=$PWD/build/native-contracts" "-PcliHttp=$kind" \
    :app:macosArm64Test :app:linkDebugTestLinuxX64 \
    :app:linkDebugExecutableMacosArm64 :app:linkDebugExecutableLinuxX64
  for target in macosArm64 linuxX64; do
    dir="build/tests/$target/cli-http"
    mkdir -p "$dir"
    cp "cli/app/build/bin/$target/debugExecutable/skrape-$kind.kexe" "$dir/skrape-$kind"
    cp cli/http/check.py cli/http/listings.py examples/published-kmp/online/quote.html "$dir/"
  done
  if [[ "$kind" = public ]]; then
    cp cli/app/build/bin/linuxX64/debugTest/test.kexe build/tests/linuxX64/cli-http/policy
  fi
done
cd build/tests/macosArm64/cli-http
otool -L ./skrape-public
python3 check.py ./skrape-public ./skrape-fixture quote.html
python3 -B listings.py ./skrape-fixture
