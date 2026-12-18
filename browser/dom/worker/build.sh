#!/usr/bin/env bash
# Release build host: Apple Silicon. Consumers need only the published JVM artifact.
set -euo pipefail
cd "$(dirname "$0")"
root="$(cd ../../.. && pwd)"
export DEVELOPER_DIR="${DEVELOPER_DIR:-$(xcode-select -p)}"
sdk=$(xcrun --sdk macosx --show-sdk-path)
deps="${KONAN_DATA_DIR:-$HOME/.konan}/dependencies"
tools="$deps/llvm-21-aarch64-macos-essentials-97/bin"
mkdir -p build/{ng,mac,linux,x64,host-source}

if [[ ! -s build/ng.tar.gz ]]; then
    curl -fsSL --retry 3 --proto '=https' --proto-redir '=https' \
        https://codeload.github.com/quickjs-ng/quickjs/tar.gz/refs/tags/v0.18.0 -o build/ng.tar.gz
fi
echo '28bcd89aa3683fd2a946537e5ce3f11cc46b5cbf3383c7561aaef3df5ff9f1dd  build/ng.tar.gz' | shasum -a 256 -c -
tar -xf build/ng.tar.gz -C build/ng --strip-components=1
diff -b QUICKJS-LICENSE build/ng/LICENSE
# Type-check the page globals without lib.dom, then embed a standalone script.
mkdir -p build/typescript
cp package.json package-lock.json build/typescript/
npm ci --prefix build/typescript --ignore-scripts --include=dev --no-audit --no-fund
modules=build/typescript/node_modules
tsc="$modules/typescript/bin/tsc"
node "$tsc" --project tsconfig.json
# Convert the pinned ES module to a synchronous script for QuickJS's lazy global.
diff -b POLYWASM-LICENSE "$modules/polywasm/LICENSE.md"
cp "$modules/polywasm/index.min.js" build/polywasm.js
node "$tsc" --allowJs --target es2022 --module commonjs --outDir build/cjs build/polywasm.js
python3 - <<'PY'
from pathlib import Path
import json
wasm = Path('build/cjs/polywasm.js').read_text()
Path('build/wasm.js').write_text('(() => { const exports = {};\n' + wasm + '\nreturn exports.WebAssembly })()')
js = json.dumps(Path('build/bootstrap.js').read_text(), ensure_ascii=False).replace('$', '\\$')
Path('build/host-source/Bootstrap.kt').write_text('package it.skrape.script.host\ninternal const val HOST_JS = '+js+'\n')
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
compile() {
    local dir="build/$1" src name
    shift
    local sources=(quickjs libregexp libunicode dtoa engine io)
    if [[ $dir != build/mac ]]; then sources+=(lockdown); fi
    local objects=()
    for name in "${sources[@]}"; do
        src="build/ng/$name.c"
        if [[ -f c/$name.c ]]; then src="c/$name.c"; fi
        # Build qjsc once, using the exact same QuickJS sources as the three little-endian targets.
        if [[ $dir == build/mac && $name == engine ]]; then
            "$@" -O2 -std=gnu11 build/ng/{qjsc,quickjs-libc}.c "${objects[@]}" -o build/qjsc
            build/qjsc -C -s -n host.js -N host_js -o build/bootstrap.h build/bootstrap.js
            build/qjsc -C -s -n wasm.js -N wasm_js -o build/wasm.h build/wasm.js
        fi
        "$@" -O3 -std=gnu11 -fPIC -Ibuild/ng -Ibuild -c "$src" -o "$dir/$name.o"
        objects+=("$dir/$name.o")
    done
    "$tools/llvm-ar" rcs "$dir/libworker.a" "${objects[@]}"
}
compile mac xcrun clang -isysroot "$sdk" -mmacosx-version-min=14.0
linux() {
    local triple="$2-unknown-linux-gnu"
    local sysroot="$deps/$triple-gcc-8.3.0-glibc-$3-kernel-4.9-2/$triple/sysroot"
    if [[ ! -d "$sysroot" ]]; then
        if [[ $1 == linux ]]; then provision linux_arm64; else provision linux_x64; fi
    fi
    compile "$1" "$tools/clang" --target="$triple" --sysroot="$sysroot"
}
linux linux aarch64 2.25
linux x64 x86_64 2.19
"$root/gradlew" -p . linkReleaseExecutableLinuxArm64 linkReleaseExecutableLinuxX64 \
    linkReleaseExecutableMacosArm64 jvmTest macosArm64Test "$@"
out="$PWD/build/bundle/it/skrape/dom"
mkdir -p "$out"
for target in linuxX64 linuxArm64 macosArm64; do
    cp "build/bin/$target/releaseExecutable/renderer.kexe" "$out/$target"
done
cp QUICKJS-LICENSE POLYWASM-LICENSE "$out/"
cp "$root/html-parser/src/commonMain/resources/META-INF/skrapeit-html-parser/THIRD-PARTY-NOTICES.txt" "$out/"
(cd "$out" && shasum -a 256 linuxX64 linuxArm64 macosArm64 > SHA256SUMS)
