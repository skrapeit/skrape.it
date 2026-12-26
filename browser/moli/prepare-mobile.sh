#!/usr/bin/env bash
# Producer step. Replace the three pinned ZIPs here when Moli publishes stable builds.
set -euo pipefail
cd "$(dirname "$0")"
: "${ANDROID_NDK_HOME:?Point ANDROID_NDK_HOME at the Android NDK (tested with r28c)}"
clang="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/darwin-x86_64/bin/clang"
test -x "$clang" || { echo "Expected the macOS NDK at $ANDROID_NDK_HOME" >&2; exit 1; }
input=${MOLI_ARCHIVES:-"$PWD/build/downloads"}
mkdir -p "$input" build
stage=$(mktemp -d "$PWD/build/moli.XXXXXXXX")
trap 'rm -rf -- "$stage"' EXIT

# Moli 41f1160b783ea10801ccdf3a8065232cd3ac3cd1, ABI 2.
unpack() {
    local target=$1 id=$2 sha=$3 file="$input/moli-headless-$1.zip"
    if [[ ! -f "$file" ]]; then
        gh api "repos/lexmount/moli/actions/artifacts/$id/zip" > "$stage/$target.zip"
        echo "$sha  $stage/$target.zip" | shasum -a 256 -c -
        mv "$stage/$target.zip" "$file"
    fi
    echo "$sha  $file" | shasum -a 256 -c -
    unzip -q "$file" -d "$stage/$target"
}
unpack android-arm64-v8a 17555369653 cdad7c983996b12395f599a72a807f4478a54d6f412e3e6b1714a22926b5f211
unpack android-x86_64 17554958651 1f145b0044409236533084566213c14bc5126a90edde574dc3ebd0118b0b1a88
unpack ios 17558885636 bc52baab1a86319a0482c645fc4435ddf79dc77e62632e2b3af65d6af9cd8cc8
(cd "$stage/ios" && shasum -a 256 -c SHA256SUMS && unzip -q MoliHeadless.xcframework.zip)

for abi in arm64-v8a x86_64; do
    arch=x86_64
    if [[ "$abi" == arm64-v8a ]]; then arch=aarch64; fi
    src="$stage/android-$abi"
    lib="$stage/jniLibs/$abi"
    (cd "$src" && shasum -a 256 -c "SHA256SUMS-$abi")
    mkdir -p "$lib"
    cp "$src/jniLibs/$abi/"*.so "$lib/"
    "$clang" --target="$arch-linux-android28" -std=c11 -O2 -Wall -Werror -fPIC -shared \
        -I"$src/include" src/androidMain/c/moli.c -L"$lib" -lmoli_headless \
        -Wl,-z,defs,-z,max-page-size=16384,-soname,libskrapeit_moli.so -o "$lib/libskrapeit_moli.so"
done

cmp "$stage/android-arm64-v8a/include/moli_headless.h" "$stage/android-x86_64/include/moli_headless.h"
for slice in ios-arm64 ios-arm64-simulator; do
    platform=device
    if [[ "$slice" == *simulator ]]; then platform=simulator; fi
    cmp "$stage/android-arm64-v8a/include/moli_headless.h" "$stage/ios/MoliHeadless.xcframework/$slice/Headers/moli_headless.h"
    cat > "$stage/$slice.def" <<EOF
headers = moli_headless.h
package = it.skrape.browser.moli.c
staticLibraries = libMoliHeadless.a
libraryPaths = $PWD/build/runtime/ios/MoliHeadless.xcframework/$slice
linkerOpts = $(cat "$stage/ios/$platform-linker-flags.txt")
EOF
done
mkdir -p "$stage/runtime"
for target in android-arm64-v8a ios; do
    dest="$stage/runtime/${target%%-*}-resources/META-INF/skrapeit-browser-moli"
    mkdir -p "$dest"
    cp -R "$stage/$target/licenses" "$stage/$target/LICENSE-MIT" "$stage/$target/LICENSE-APACHE" "$dest/"
done
mv "$stage/ios" "$stage/jniLibs" "$stage/"*.def "$stage/runtime/"
rm -rf -- "$PWD/build/runtime"
mv "$stage/runtime" build/runtime
