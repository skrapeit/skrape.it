#!/usr/bin/env bash
# Run after check-native-contracts.sh on Apple Silicon. Keep both the repository and consumer external.
set -euo pipefail
cd "$(dirname "$0")/../.."
version=${1:?Pass the staged Native rehearsal version}
[[ "$version" = 0.0.0-native-contracts ]] || { echo "Expected the local Native rehearsal version" >&2; exit 1; }
scratch=$(mktemp -d "${TMPDIR:-/tmp}/skrape-online.XXXXXXXX")
trap 'rm -rf "$scratch"' EXIT
source=examples/published-kmp/online
mkdir -p "$scratch/app/gradle"
cp -R build/native-contracts "$scratch/maven"
cp -R "$source"/{src,build.gradle.kts,settings.gradle.kts,fixture.py,quote.html} "$scratch/app/"
cp gradle/libs.versions.toml "$scratch/app/gradle/"
cp -R cli/engine/src/commonMain "$scratch/app/engine"

# Package the very same workers checked in the JVM publication, with the corresponding notices.
artifact=skrapeit-browser-dom-jvm
jar="$scratch/maven/it/skrape/$artifact/$version/$artifact-$version.jar"
unzip -q "$jar" 'it/skrape/dom/*' -d "$scratch"
bundle="$scratch/it/skrape/dom"
./gradlew -p "$scratch/app" -PskrapeitVersion="$version" -PskrapeitRepository="$scratch/maven" \
  "-Dorg.gradle.jvmargs=-Xmx2g -Dfile.encoding=UTF-8" installJvm \
  linkDebugExecutableMacosArm64 linkDebugExecutableLinuxX64 linkDebugExecutableLinuxArm64
for target in macosArm64 linuxX64 linuxArm64; do
  dir="$scratch/app/$target"
  mkdir -p "$dir"
  cp "$scratch/app/build/bin/$target/debugExecutable/online.kexe" "$dir/online"
  cp "$scratch/app"/{fixture.py,quote.html} "$dir"
  cp "$bundle/$target" "$bundle"/{SHA256SUMS,*LICENSE,*NOTICES.txt} "$dir"
  if [[ $target != macosArm64 ]]; then
    mkdir -p "build/tests/$target/online"
    cp "$dir"/* "build/tests/$target/online/"
  fi
done
cd "$scratch/app"
python3 fixture.py java -cp 'build/jvm/*' it.skrape.consumer.MainKt
cd macosArm64
python3 fixture.py ./online macosArm64 "$(awk '$2=="macosArm64" {print $1}' SHA256SUMS)"
