#!/usr/bin/env bash
# Release build host: Apple Silicon. Consumers need only the published JVM artifact.
set -euo pipefail
cd "$(dirname "$0")"
root="$(cd ../../.. && pwd)"
export DEVELOPER_DIR="${DEVELOPER_DIR:-$(xcode-select -p)}"
sdk=$(xcrun --sdk macosx --show-sdk-path)
deps="${KONAN_DATA_DIR:-$HOME/.konan}/dependencies"
tools="$deps/llvm-21-aarch64-macos-essentials-97/bin"
"$root/gradlew" -p . resolveQuickJs "$@"
native="$PWD/build/sdk"
mkdir -p build/{mac,linux,x64}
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

# Use the very same sysroots as Kotlin/Native for cross compilation.
"$root/gradlew" -p "$root" :dsl:compileKotlinLinuxX64 :dsl:compileKotlinLinuxArm64 :dsl:compileKotlinMacosArm64 "$@"
# A clean Gradle cache may not have linked a Linux executable yet.
provision() {
    local target=$1 konan
    konan=$(cat "$root/dsl/build/konan.txt")
    printf 'fun main() {}\n' > build/probe.kt
    "$konan/bin/konanc" build/probe.kt -target "$target" -o build/probe
}
if [[ ! -x "$tools/clang" ]]; then provision linux_arm64; fi
qjsc="$native/macosArm64/qjsc"
"$qjsc" -C -s -n host.js -N host_js -o build/bootstrap.h build/bootstrap.js
"$qjsc" -C -s -n wasm.js -N wasm_js -o build/wasm.h build/wasm.js
compile() {
    local dir="build/$1" sdk_dir="$native/$2" name
    shift 2
    local sources=(engine io)
    if [[ $dir != build/mac ]]; then sources+=(lockdown); fi
    local objects=()
    for name in "${sources[@]}"; do
        "$@" -O3 -std=gnu11 -fPIC -I"$sdk_dir" -Ibuild -c "c/$name.c" -o "$dir/$name.o"
        objects+=("$dir/$name.o")
    done
    cp "$sdk_dir/libquickjs.a" "$dir/libworker.a"
    "$tools/llvm-ar" rcs "$dir/libworker.a" "${objects[@]}"
}
compile mac macosArm64 xcrun clang -isysroot "$sdk" -mmacosx-version-min=14.0
linux() {
    local triple="$2-unknown-linux-gnu"
    local sysroot="$deps/$triple-gcc-8.3.0-glibc-$3-kernel-4.9-2/$triple/sysroot"
    if [[ ! -d "$sysroot" ]]; then
        if [[ $1 == linux ]]; then provision linux_arm64; else provision linux_x64; fi
    fi
    compile "$1" "$4" "$tools/clang" --target="$triple" --sysroot="$sysroot"
}
linux linux aarch64 2.25 linuxArm64
linux x64 x86_64 2.19 linuxX64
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
