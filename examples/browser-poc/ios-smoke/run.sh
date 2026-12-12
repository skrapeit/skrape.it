#!/bin/sh
set -eu

device="${1:-booted}"
app_id=it.skrape.browserpoc.smoke
source_dir=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
build_dir="$source_dir/../build"
app="$build_dir/ios-smoke/BrowserPocSmoke.app"

mkdir -p "$app"
cp "$source_dir/Info.plist" "$app/Info.plist"

# Dead-strip unused Kotlin framework symbols when using a newer SDK with an older runtime.
xcrun --sdk iphonesimulator swiftc \
    -parse-as-library -target arm64-apple-ios18.0-simulator \
    -Xlinker -dead_strip -Xlinker -weak_framework -Xlinker CoreGraphics \
    -F "$build_dir/bin/iosSimulatorArm64/debugFramework" -framework BrowserPoc \
    "$source_dir/App.swift" -o "$app/BrowserPocSmoke"

xcrun simctl install "$device" "$app"
trap 'xcrun simctl uninstall "$device" "$app_id" >/dev/null 2>&1 || true' EXIT
output=$(xcrun simctl launch --console-pty "$device" "$app_id" 2>&1)
printf '%s\n' "$output"
case "$output" in
    *"PASS: WKWebView"*) ;;
    *) exit 1 ;;
esac
