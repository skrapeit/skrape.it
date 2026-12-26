# Moli for Kotlin Multiplatform

This is an opt-in build for testing the [Moli mobile preview](https://github.com/skrapeit/skrape.it/discussions/281#discussioncomment-20651567).
The default build continues to publish the existing JVM library. Temporary upstream
artifacts stay out of Git and remote Maven repositories.

## Consume a staged build

After configuring the [local repository](../../examples/published-kmp/settings.gradle.kts),
add one dependency in a project targeting JVM, Android and iOS ARM64.

```kotlin
commonMain.dependencies {
    implementation("it.skrape:skrapeit-browser-moli:2.0.0-SNAPSHOT")
}
```

The [example](../../examples/published-kmp/moli/src/commonMain/kotlin/Article.kt)
uses the same factory on each target.

```kotlin
import it.skrape.browser.extract
import it.skrape.browser.moli.moliBrowser
import it.skrape.browser.skrape

suspend fun articleTitle(articleUrl: String): String = skrape(moliBrowser()) {
    request {
        url = articleUrl
        actions {
            waitFor("h1")
            javascript("await Promise.resolve(); document.querySelector('h1').textContent += ' ✓'")
        }
    }
    extract { "h1" { text } }
}
```

| Target | Runtime |
| --- | --- |
| JVM 17+ | [Existing desktop adapter](README.md) with its managed executable, cache and optional offline bundle |
| Android API 28+, ARM64 and x86-64 | AAR with both ABIs, JNI bridge and Internet permission |
| iOS 14+, ARM64 device and Apple Silicon simulator | Kotlin/Native interop with the matching static library and linker options |

The mobile application needs no runtime download, custom JNI code or separate XCFramework.
Link one copy of Moli and V8. On Android avoid conflicting copies of `libc++_shared.so`.
The engine runs in the app process. Each render has its own temporary profile.
Use the [remote backend](../remote/README.md) for browser-hosted JS or process isolation.

## Embedded behavior

- A CSS wait followed by a script, either or neither, runs through the
  [C render API](https://github.com/lexmount/moli/blob/v1.1.34/moli-headless/README.md).
  The script may await Promises. Responses preserve status and repeated header fields.
  HTTP 204 and 205 have no renderable document and raise `BrowserFailure` on mobile.
- Other sequences use one in-memory CDP session. The page, navigation tracking and
  command handling are shared with the desktop pipe. No listening port is needed.
  A failed request is never replayed. Cancellation joins native calls before cleanup.
- Embedded Moli lacks layout hit testing. `click` activates the DOM element, so the
  event has `isTrusted == false`. Use `press(Key.Enter)` where keyboard submission
  is appropriate. Mobile request headers and proxies are rejected before navigation.
- Android uses the [default trust anchors](https://github.com/lexmount/moli/blob/v1.1.34/moli-headless/android/README.md#https-trust).
  Domain-specific Network Security Config rules and pinning do not apply to Moli.

## Stage the preview as a maintainer

Use the [project toolchain](../../CONTRIBUTE.md) on Apple Silicon with Xcode,
Android SDK 37 and the Android NDK (tested with r28c). Set `ANDROID_NDK_HOME`.
The preparation script uses the authenticated GitHub CLI to retrieve three
temporary archives. To reuse downloaded files, set `MOLI_ARCHIVES` to an absolute
directory with `moli-headless-android-arm64-v8a.zip`, `moli-headless-android-x86_64.zip`
and `moli-headless-ios.zip`. Only the producer needs these inputs.

Run from the root of the checkout. Use a separate repository to keep the KMP
metadata apart from the JVM-only snapshot of the same version.

```sh
repo="$PWD/build/moli-repo"
bash browser/moli/prepare-mobile.sh
./gradlew -PmoliMobile=true -Pkotlin.mpp.enableCInteropCommonization=true \
    :browser:moli:check :browser:moli:checkKotlinAbi :browser:cdp:check \
    :dsl:publishToMavenLocal :html-parser:publishToMavenLocal \
    :fetcher:base:publishToMavenLocal :fetcher:async:publishToMavenLocal \
    :browser:publishToMavenLocal :browser:cdp:publishToMavenLocal \
    :browser:moli:publishToMavenLocal "-Dmaven.repo.local=$repo"
./gradlew :verification:verifyMoliPublication "-PskrapeitRepository=$repo"
```

The script verifies the archives, compares the headers, builds the JNI bridge
and prepares both Apple slices. Repeat it after cleaning `browser/moli/build`.
The verifier checks metadata, JVM dependencies, documentation, Android minimum
SDK, ABI-specific libraries and the static archives inside both interop KLIBs.

Start `./gradlew :verification:run` in another terminal for the loopback test pages,
then run the independent consumer on the same Mac.

```sh
./gradlew -p examples/published-kmp -PmoliMobile=true "-PskrapeitRepository=$repo" \
    :moli:compileCommonMainKotlinMetadata :moli:compileAndroidMain \
    :moli:jvmTest :moli:iosSimulatorArm64Test :moli:linkDebugFrameworkIosArm64
```

## Switch to official builds

Replace the three preview inputs and checksums in [prepare-mobile.sh](prepare-mobile.sh)
with immutable public releases. If upstream supplies Gradle variants, wire them into
[kmp.gradle.kts](kmp.gradle.kts) and retire the corresponding packaging steps.
Verify the ABI and notices, repeat the consumer checks and test on physical devices.
Then promote the KMP build to the regular publication path and remove the preview gate.
Keep the JVM-only constructors for applications that configure executable paths.
