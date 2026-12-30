#!/usr/bin/env bash
# Sourced by the developer build and the full contract tests from the project root.
artifact=skrapeit-browser-dom-jvm
python3 cli/dom/images.py "build/native-contracts/it/skrape/$artifact/$version/$artifact-$version.jar"
link_cli() {
    local variant=$1 target
    shift
    if [[ "$variant" = embedded-public ]]; then
        set -- "$@" :app:macosArm64Components :app:linuxX64Components
        if [[ -n "${CLI_CANDIDATE:-}" ]]; then set -- "$@" "-PcliRelease=$CLI_CANDIDATE"; fi
    fi
    ./gradlew --max-workers=3 -p cli "-PskrapeitVersion=$version" \
        "-PskrapeitRepository=$PWD/build/native-contracts" "$@" \
        :app:linkReleaseExecutableMacosArm64 :app:linkReleaseExecutableLinuxX64
    # A cache hit replaces the entire releaseExecutable directory on the next link.
    for target in macosArm64 linuxX64; do
        mkdir -p "cli/build/linked/$target"
        cp "cli/app/build/bin/$target/releaseExecutable/skrape-$variant.kexe" "cli/build/linked/$target/"
    done
}

link_public_cli() {
    link_cli embedded-public -PcliDom=embedded -PcliHttp=public
}
