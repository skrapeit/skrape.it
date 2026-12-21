# Installation

Use **2.0.0-SNAPSHOT** for every `it.skrape` module. Start with `skrapeit` for HTTP,
`skrapeit-html-parser` for strings, or a browser adapter for JavaScript.
[Choose a recipe](recipes.md) · [Run the JVM project](README.md) · [Gradle setup](#gradle) · [Maven setup](#maven)

## Packages and targets

The table lists Gradle artifacts. **JVM** requires Java 17+, **Android** API 26+,
**iOS** covers `iosArm64` and `iosSimulatorArm64`, and **JS** runs on Node and in browsers.
The [standalone parser and DSL](../../html-parser/README.md#platforms) add 12 more targets.

| Artifact in `it.skrape` | KMP targets | Use it for |
| --- | --- | --- |
| [`skrapeit`](fetch.md) | JVM, Android, iOS, JS | Parsing, HTTP, assertions and response extraction in one dependency |
| [`skrapeit-html-parser`](parse.md) | All 17 | HTML and XML strings, CSS, typed extractors |
| `skrapeit-dsl` | All 17 | Shared DSL markers and exception types, pulled in automatically |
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
| [`skrapeit-browser-lightpanda`](../../browser/lightpanda/README.md) | JVM | Lightpanda on Linux and macOS |
| [`skrapeit-browser-moli`](../../browser/moli/README.md) | JVM | Run JavaScript with Moli. Interact with forms on Linux and macOS |
| [`skrapeit-extension-ktor`](../../extension/ktor/README.md) | JVM | `expectHtml` on a Ktor client response |
| [`skrapeit-extension-mock-mvc`](../../extension/mock-mvc/README.md) | JVM | `andExpectHtml` on a Spring test result |

The 17 targets are `jvm`, `android`, `js`, `iosArm64`, `iosSimulatorArm64`, `iosX64`,
`macosArm64`, `linuxX64`, `linuxArm64`, `mingwX64`, `tvosArm64`, `tvosSimulatorArm64`,
`watchosArm64`, `watchosDeviceArm64`, `watchosSimulatorArm64`, `wasmJs` and `wasmWasi`.
The extra targets apply only to the parser and DSL. [Check the publication matrix](../../tools/verification/src/main/kotlin/it/skrape/verification/Publication.kt).

## Gradle

Add this repository alongside Maven Central where your build resolves dependencies.
With centralized repositories, put it inside `dependencyResolutionManagement.repositories` in `settings.gradle.kts`.

```kotlin
repositories {
    mavenCentral()
    maven("https://central.sonatype.com/repository/maven-snapshots/") {
        mavenContent { snapshotsOnly() }
        content { includeGroup("it.skrape") }
    }
}
```

For a JVM project or Android app use the dependencies block in `build.gradle.kts`.

```kotlin
dependencies {
    implementation("it.skrape:skrapeit:2.0.0-SNAPSHOT")
}
```

For Kotlin Multiplatform, share the extractor and put platform-specific factories in their source sets.
This example assumes all targets use the HTTP library and only the JVM needs local JavaScript.

```kotlin
kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation("it.skrape:skrapeit:2.0.0-SNAPSHOT")
        }
        jvmMain.dependencies {
            implementation("it.skrape:skrapeit-browser-dom:2.0.0-SNAPSHOT")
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

## Maven

JVM consumers use `-jvm` for multiplatform artifacts, including `skrapeit-jvm` and
`skrapeit-html-parser-jvm`. JVM-only adapters keep the names in the table.

```xml
<repositories>
  <repository>
    <id>central-snapshots</id>
    <url>https://central.sonatype.com/repository/maven-snapshots/</url>
    <releases><enabled>false</enabled></releases>
    <snapshots><enabled>true</enabled></snapshots>
  </repository>
</repositories>
<dependencies>
  <dependency>
    <groupId>it.skrape</groupId>
    <artifactId>skrapeit-jvm</artifactId>
    <version>2.0.0-SNAPSHOT</version>
  </dependency>
</dependencies>
```

## Refresh a snapshot

The [snapshot job](https://github.com/skrapeit/skrape.it/actions/workflows/build.yml) publishes
after CI passes. A snapshot can change under the same version. Use `--refresh-dependencies`
with Gradle or `-U` with Maven to pick up a newer publication.
The [consumer examples](../../examples/README.md) also accept a locally staged repository.
