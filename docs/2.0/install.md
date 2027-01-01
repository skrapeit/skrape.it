# Installation

For Kotlin projects, start with `it.skrape:skrapeit:2.0.0-rc.3`. It includes
the HTML and XML parser, HTTP client and assertions. For saved markup alone,
use `skrapeit-html-parser`. Add a [browser](browser.md) only if the page needs it.

Working in a shell or setting up an agent? [Install the CLI](../cli/first-job.md#install)
or [connect a local MCP client](../cli/local-mcp.md). Both work without Gradle.

[Gradle](#gradle) · [Maven](#maven) · [All Kotlin packages](#packages-and-targets) · [Try your first value](first-value.md#in-kotlin)

## Gradle

Use Maven Central where your build resolves dependencies.
With centralized repositories, put it inside `dependencyResolutionManagement.repositories` in `settings.gradle.kts`.

```kotlin
repositories {
    mavenCentral()
}
```

For a JVM project or Android app use the dependencies block in `build.gradle.kts`.

```kotlin
dependencies {
    implementation("it.skrape:skrapeit:2.0.0-rc.3")
}
```

For Kotlin Multiplatform, share the extractor and put platform-specific factories in their source sets.
This example assumes all targets use the HTTP library and only the JVM needs local JavaScript.

```kotlin
kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation("it.skrape:skrapeit:2.0.0-rc.3")
        }
        jvmMain.dependencies {
            implementation("it.skrape:skrapeit-browser-dom:2.0.0-rc.3")
        }
    }
}
```

The JVM artifact includes skrape{it} Browser for glibc Linux x64/ARM64 and macOS 14+ ARM64.
`domBrowser()` starts the matching executable automatically. No separate browser installation
or download at startup is required. [Check host requirements](../../browser/dom/README.md#supported-hosts)
or [try an offline page](../../browser/dom/README.md#run-javascript-offline).

Each adapter includes the shared browser API and parser. For browser-only extraction, the
adapter is the only skrape{it} dependency you need.

## Packages and targets

**A published target and a browser runtime answer different questions.**
The table covers Kotlin dependencies. The [native CLI](../cli/README.md) is a
separate executable. Its [desktop HTTP and DOM modules](../decisions/0008-native-online.md)
are built from source and are outside the RC.3 Maven matrix. The experimental
[portable renderer](../../browser/dom/portable/README.md) covers 17 targets
for trusted offline fixtures.

The table lists Gradle artifacts. **JVM** requires Java 17+, **Android** API 26+,
**iOS** covers `iosArm64` and `iosSimulatorArm64`, and **JS** runs on Node and in browsers.
The [standalone parser and DSL](../../html-parser/README.md#platforms) add 12 more targets.
The optional [Markdown converter](markdown.md) uses the same targets in development builds.

| Artifact in `it.skrape` | KMP targets | Use it for |
| --- | --- | --- |
| [`skrapeit`](fetch.md) | JVM, Android, iOS, JS | Parsing, HTTP, assertions and response extraction in one dependency |
| [`skrapeit-html-parser`](parse.md) | All 17 | HTML and XML strings, CSS, typed extractors and [link previews in development builds](extractors.md#read-a-link-preview) |
| `skrapeit-dsl` | All 17 | Shared DSL markers and exception types, pulled in automatically |
| [`skrapeit-markdown`](markdown.md) | All 17 | Convert a document or selected element to Markdown (unreleased after rc.3) |
| [`skrapeit-fetcher-base`](custom.md) | JVM, Android, iOS, JS | Requests, responses and your own `Fetcher<T>` |
| [`skrapeit-fetcher-async`](fetch.md) | JVM, Android, iOS, JS | Suspending HTTP through Ktor |
| [`skrapeit-assertions`](parse.md) | JVM, Android, iOS, JS | DOM and HTTP matchers |
| [`skrapeit-assertions-kotlinx-html`](parse.md#match-markup-with-kotlinxhtml) | JVM, Android, iOS, JS | Compare expected markup with kotlinx.html |
| [`skrapeit-browser`](browser.md) | JVM, Android, iOS, JS | Actions, snapshots and the `BrowserBackend` contract |
| [`skrapeit-browser-dom`](../../browser/dom/README.md) | JVM, Android, iOS, JS | Bundled skrape{it} Browser on [supported JVM hosts](../../browser/dom/README.md#supported-hosts). Supply renderer and transport elsewhere |
| [`skrapeit-browser-webview`](../../browser/webview/README.md) | JVM, Android, iOS, JS | Shared API with on-device engines on Android and iOS only |
| [`skrapeit-browser-remote`](../../browser/remote/README.md) | JVM, Android, iOS, JS | Client on all four platforms, server on JVM |
| [`skrapeit-browser-htmlunit`](../../browser/htmlunit/README.md) | JVM | Run scripts in-process |
| [`skrapeit-browser-playwright`](../../browser/playwright/README.md) | JVM | Managed Chromium |
| [`skrapeit-browser-cdp`](../../browser/cdp/README.md) | JVM | Drive your Chromium Headless Shell |
| [`skrapeit-browser-blood`](../../browser/blood/README.md) | JVM | Managed Blood Browser on Linux ARM64 (snapshot preview after rc.3) |
| [`skrapeit-browser-lightpanda`](../../browser/lightpanda/README.md) | JVM | Lightpanda on Linux and macOS |
| [`skrapeit-browser-moli`](../../browser/moli/README.md) | JVM | Render with an optional CSS wait |
| [`skrapeit-extension-ktor`](../../extension/ktor/README.md) | JVM | `expectHtml` on a Ktor client response |
| [`skrapeit-extension-mock-mvc`](../../extension/mock-mvc/README.md) | JVM | `andExpectHtml` on a Spring test result |

The 17 targets are `jvm`, `android`, `js`, `iosArm64`, `iosSimulatorArm64`, `iosX64`,
`macosArm64`, `linuxX64`, `linuxArm64`, `mingwX64`, `tvosArm64`, `tvosSimulatorArm64`,
`watchosArm64`, `watchosDeviceArm64`, `watchosSimulatorArm64`, `wasmJs` and `wasmWasi`.
[Check the publication matrix](../../tools/verification/src/main/kotlin/it/skrape/verification/Publication.kt).

## Kotlin/JS with Yarn

When using the HTTP client, pin `ws` in the root `build.gradle.kts`.
Ktor 3.6.2 and 3.6.3 request an older copy in their own npm workspace.
The [Yarn resolution](https://classic.yarnpkg.com/en/docs/selective-version-resolutions/)
also covers that copy. For Kotlin 2.5 tests, update Mocha's `glob` without
changing the callback API used by Karma. Put the imports at the top of
the file and the configuration after the plugins block.

```kotlin
import org.jetbrains.kotlin.gradle.targets.js.yarn.YarnPlugin
import org.jetbrains.kotlin.gradle.targets.js.yarn.YarnRootExtension

plugins.withType<YarnPlugin> {
    extensions.configure<YarnRootExtension> {
        resolution("ws", "8.23.4")
        resolution("**/mocha/glob", "15.0.14")
    }
}
```

Run `./gradlew kotlinUpgradeYarnLock --rerun-tasks` to regenerate the npm
manifest as well as the lockfile. In `kotlin-js-store/yarn.lock`, check
the resolved `version` under each `ws@` entry. An older requested version
can still appear in the entry heading. Commit the reviewed lockfile.

## Maven

JVM consumers use `-jvm` for multiplatform artifacts, including `skrapeit-jvm` and
`skrapeit-html-parser-jvm`. JVM-only adapters keep the names in the package table.

```xml
<dependencies>
  <dependency>
    <groupId>it.skrape</groupId>
    <artifactId>skrapeit-jvm</artifactId>
    <version>2.0.0-rc.3</version>
  </dependency>
</dependencies>
```

## Test a local candidate

To test an unpublished build, [stage it locally](../../CONTRIBUTE.md#rehearse-a-release).
Pass the absolute path of the staged repository as
`-PskrapeitRepository=/path/to/repository` to the [quickstart](README.md) or
[consumer projects](../../examples/README.md). For development builds see the
[separate snapshot instructions](../releases/snapshot.md).
