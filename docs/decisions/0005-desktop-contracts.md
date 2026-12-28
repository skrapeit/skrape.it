# Qualify shared desktop contracts separately from the release

[Issue #437](https://github.com/skrapeit/skrape.it/issues/437) ·
[Release targets](0001-kmp-first-release.md) ·
[Local check](../../tools/verification/check-native-contracts.sh)

## Decision

Keep the Kotlin 2.0.0 publications, imports and ABI baselines unchanged.
Use a local rehearsal version, `0.0.0-native-contracts`, to qualify the
existing public contracts on macOS ARM64 and glibc Linux x64. Linux ARM64
has its own execution job. Enabling these targets in a published library
requires a separate release decision after the
[consumer checks](https://github.com/skrapeit/skrape.it/issues/440).

The following are direct dependencies on desktop Native, in addition to
the Kotlin standard library. Coordinates use the group `it.skrape` unless
qualified. The KMP root selects the platform. Each target POM names its
platform dependencies explicitly.

| Module | Direct dependencies |
| --- | --- |
| `skrapeit-dsl` | None |
| `skrapeit-html-parser` | `skrapeit-dsl` |
| `skrapeit-fetcher-base` | `skrapeit-dsl`, `org.jetbrains.kotlinx:kotlinx-serialization-json`, Ktor HTTP and coroutines |
| `skrapeit-browser` | `skrapeit-fetcher-base`, `skrapeit-html-parser`, `skrapeit-dsl`, Ktor HTTP and coroutines |
| `skrapeit-browser-dom` | `skrapeit-browser`, Ktor HTTP, coroutines and [Okio for the desktop worker](0007-native-dom-worker.md) |

Ktor HTTP is `io.ktor:ktor-http`. Coroutines are
`org.jetbrains.kotlinx:kotlinx-coroutines-core`. Both appear in the Native link
graph. Shared code handles URLs, requests, responses, cookies, headers,
actions and navigation. The [consumer](../../examples/published-kmp/src/commonTest/kotlin/it/skrape/consumer/PublishedDomTest.kt)
depends on the DOM module and injects a single-hop transport and a renderer.
It checks that a redirect sets an HttpOnly cookie and a subsequent document
resumes only the remaining actions.

[Native HTTP](https://github.com/skrapeit/skrape.it/issues/438) belongs in
`:fetcher:async`. Its engine owns TLS, cancellation and response limits.
The [desktop DOM host](0007-native-dom-worker.md) owns
isolation, process lifetime and worker selection. A library caller can
supply a compatible worker. A CLI controlling its own entry point can
launch a private worker role from the same file. Keep the renderer in a
separate process in either layout. The shared browser contracts remain independent of the HTTP engine
and QuickJS. The JVM DOM publication still requires its worker.
The aggregate, Android, parser and CLI builds retain their existing graphs.

## Reproduce the check

Run `bash tools/verification/check-native-contracts.sh` from the checkout
on Apple Silicon. Use JDK 25, the Gradle wrapper (9.9.4), Kotlin 2.5.0,
Android SDK 37.0 and Xcode 26.4 or newer in the 26.x series. These are
the qualification toolchains. Shared metadata and Dokka use the Android
and Apple targets even when only desktop binaries are staged.

| Target | Build baseline | Runtime check |
| --- | --- | --- |
| macOS ARM64 | macOS 12.0 deployment target | Apple Silicon on `macos-26` |
| Linux x64 | GNU sysroot with glibc 2.19, kernel 4.9 headers | `ubuntu-latest` x64 |
| Linux ARM64 | GNU sysroot with glibc 2.25, kernel 4.9 headers | `ubuntu-24.04-arm` |

These lower bounds come from the pinned Kotlin/Native toolchain. A final
application can impose higher requirements. CI tests the hosts shown
above and makes no oldest-distribution or musl compatibility claim.

The [desktop HTTP extension](0006-desktop-http.md) also stages
`skrapeit-fetcher-async` with `skrapeit-fetcher-base`, Ktor client core and
Ktor client engine defaults. It adds the JVM variants of DSL, fetcher base
and fetcher async for an independent reference run. Install Python 3 and
OpenSSL 3 for the local test fixture.

The script enables `-PnativeContracts=true` only with the rehearsal version
and Maven Central publishing disabled. It compares all KLIB declarations
with the regular ABI, runs macOS tests and stages six root publications,
eighteen desktop variants and three JVM variants under `build/native-contracts`. The repository
is intentionally partial. Its metadata retains redirects for existing
targets whose artifacts are checked in the regular CI staging job.
Do not distribute it.

The independent Gradle consumer resolves `it.skrape` exclusively from that
directory. The [workflow](../../.github/workflows/native-contracts.yml)
runs each cross-compiled Linux test binary on its matching runner.
The standard [CI](../../.github/workflows/build.yml) continues to check the
full release inventory, ABI and consumers without the opt-in.
