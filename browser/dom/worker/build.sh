#!/usr/bin/env bash
# Release build host: Apple Silicon. Consumers need only the published JVM artifact.
set -euo pipefail
cd "$(dirname "$0")"
root="$(cd ../../.. && pwd)"
"$root/gradlew" -p . resolveQuickJs "$@"
native="$PWD/build/sdk"
diff -b QUICKJS-LICENSE "$native/macosArm64/QUICKJS-LICENSE"
# Type-check the page globals without lib.dom, then embed a standalone script.
mkdir -p build/typescript
cp package.json package-lock.json build/typescript/
npm ci --prefix build/typescript --ignore-scripts --include=dev --no-audit --no-fund
modules=build/typescript/node_modules
tsc="$modules/typescript/bin/tsc"
node "$tsc" --project tsconfig.json
node "$modules/esbuild-wasm/bin/esbuild" bootstrap.ts --bundle --platform=neutral --target=es2022 \
    --format=iife --outfile=build/bootstrap.js
# Convert the pinned ES module to a synchronous script for QuickJS's lazy global.
diff -b POLYWASM-LICENSE "$modules/polywasm/LICENSE.md"
cp "$modules/polywasm/index.min.js" build/polywasm.js
node "$tsc" --allowJs --target es2022 --module commonjs --outDir build/cjs build/polywasm.js
python3 - <<'PY'
from pathlib import Path
wasm = Path('build/cjs/polywasm.js').read_text()
Path('build/wasm.js').write_text('(() => { const exports = {};\n' + wasm + '\nreturn exports.WebAssembly })()')
PY

mkdir -p build/headers
qjsc="$native/macosArm64/qjsc"
"$qjsc" -C -s -n host.js -N host_js -o build/headers/bootstrap.h build/bootstrap.js
"$qjsc" -C -s -n wasm.js -N wasm_js -o build/headers/wasm.h build/wasm.js
"$root/gradlew" -p . linkReleaseExecutableLinuxArm64 linkReleaseExecutableLinuxX64 \
    linkReleaseExecutableMacosArm64 jvmTest macosArm64Test "$@"
out="$PWD/build/bundle/it/skrape/dom"
mkdir -p "$out"
for target in linuxX64 linuxArm64 macosArm64; do
    cp "build/bin/$target/releaseExecutable/renderer.kexe" "$out/$target"
done
cp QUICKJS-LICENSE POLYWASM-LICENSE "$out/"
cp "$native/macosArm64/NOTICES.txt" "$out/NATIVE-NOTICES.txt"
python3 -X utf8 notices.py >> "$out/NATIVE-NOTICES.txt"
cp "$root/html-parser/src/commonMain/resources/META-INF/skrapeit-html-parser/THIRD-PARTY-NOTICES.txt" "$out/"
(cd "$out" && shasum -a 256 linuxX64 linuxArm64 macosArm64 > SHA256SUMS)
