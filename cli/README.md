# Native parser probe

[Issue #410](https://github.com/skrapeit/skrape.it/issues/410) tests one
question. Can a single executable read a saved offer in an empty environment
without a network connection or another runtime?

The probe reads up to 64 KiB of UTF-8 HTML from stdin. In the
[synthetic fixture](smoke/offer.html), the first price belongs to an accessory.
The [shared extractor](engine/src/commonMain/kotlin/it/skrape/cli/Offer.kt)
selects exactly one `main[data-offer='Schwarz – 256 GB']`, then exactly one
`.now` inside it. The en dash in the selector makes decoding observable.
It prints the ASCII digits in `data-eur-cents` followed by a newline.
Invalid UTF-8, oversized input and unresolved offers exit 1 with empty stdout.
Use synthetic inputs only. The rule and exit behavior are specific to this
experiment. There is no general recipe runner or release yet.

## Build and try it

Use the repository [build prerequisites](../CONTRIBUTE.md) and run from its
root. The build uses Gradle 9.9.4, Kotlin 2.5.0, JDK 25 and the default
Kotlin/Native release linker settings. Downloading build dependencies can
require network access. On macOS select the full Xcode installation.

On Apple Silicon run

```sh
./gradlew -p cli --max-workers=2 :engine:jvmTest :engine:macosArm64Test :app:linkReleaseExecutableMacosArm64
binary=cli/app/build/bin/macosArm64/releaseExecutable/skrape.kexe
```

On Linux x64 run

```sh
./gradlew -p cli --max-workers=2 :engine:jvmTest :engine:linuxX64Test :app:linkReleaseExecutableLinuxX64
binary=cli/app/build/bin/linuxX64/releaseExecutable/skrape.kexe
```

Check the output and run the offline test on the corresponding host.

```sh
"$binary" < cli/smoke/offer.html  # 49900
bash cli/smoke/check.sh "$binary"
```

## Repeat the measurements

The [probe workflow](../.github/workflows/cli-native.yml) downloads the
binary and test files to fresh runners without a repository checkout. The
test copies the executable outside the build tree. Its environment contains
an empty home and cache directory and an unusable `PATH`. No global install,
JVM, Node, Python or browser is needed by the executable.

- **macOS ARM64** uses [a sandbox profile](smoke/offline.sb) that denies
  network access and file writes. Only the meter and probe may execute.
  The harness uses Xcode and `sandbox-exec`.
- **Linux x64** runs unprivileged in a read-only Ubuntu 24.04 container
  pinned by digest with `--network=none` and all capabilities dropped.
  The harness uses a C compiler, binutils and Docker on Ubuntu 24.04.
  Pull the image in [check.sh](smoke/check.sh) before disconnecting the host.

Each job summary includes the build revision and tool versions, file sizes,
SHA-256 hashes, dynamic libraries and OS metadata. For each of 21 processes,
the same 194-byte fixture must yield exactly `49900`. The test-only
[meter](smoke/measure.c) measures from spawning the executable until it exits,
inside the sandbox or container, including parsing and output. It records
peak resident memory via `wait4`. The first launch has an empty application
cache. OS caches may already be warm. The next 20 launches give nearest-rank
p50 and p95. Three more launches reject empty, malformed and oversized input.

Local release builds against parser revision `7a1c1334` reported the
following dependencies. These binary requirements do not establish the
oldest supported OS. Use the job summaries for measurements on native hardware.

| Target | Observed requirements |
| --- | --- |
| macOS ARM64 | Mach-O minimum macOS 12.0. System libraries libSystem, libc++, libobjc, libresolv, Foundation and CoreFoundation. |
| Linux x64 | ELF loader `/lib64/ld-linux-x86-64.so.2`, glibc symbols through 2.14, libc, libm, libpthread, libdl, libresolv, libutil, librt, libcrypt.so.1 and libgcc_s.so.1. Tested container uses glibc 2.39. |

## Keep the library independent

`cli/` has its own [settings](settings.gradle.kts), uses the repository
wrapper and version catalog and has no publishing plugin. The dependency
points from the CLI to the [standalone parser](../html-parser/README.md).
`:engine` consumes `it.skrape:skrapeit-html-parser` and its transitive DSL
through public APIs. `:app` owns native stdin and process exit.

By default a composite build maps the published coordinates to the current
checkout. To use a [staged repository](../CONTRIBUTE.md#install-project-into-local-maven-repository),
add both flags to the build command. Only that repository can supply
`it.skrape` modules in this mode.

```sh
./gradlew -p cli -PskrapeitRepository="$PWD/build/maven-smoke-test" -PskrapeitVersion=2.0.0-rc.3 :engine:jvmTest
```

The probe workflow checks the root publication task graph with
`./gradlew --dry-run publishToMavenLocal`. Existing library CI stages and
[verifies the publication inventory](../tools/verification/src/main/kotlin/it/skrape/verification/Publication.kt)
independently. The CLI workflow has read-only repository permissions, creates
short-lived test artifacts and never creates tags or publishes a release.
