# Offline domBrowser for Kotlin Multiplatform

This experimental source build runs **trusted HTML fixtures** on the 17 QuickJS
targets. It shares the browser’s Kotlin parser, page host, timer queue and DOM
bindings. Use the [isolated browser](../README.md) for pages you do not control.

```kotlin
import it.skrape.browser.dom.portable.domBrowser

val html = domBrowser().renderHtml(
    html = """
        <button>Show time</button>
        <script>
          const button = document.querySelector("button")
          button.onclick = () => button.textContent = "18:30"
        </script>
    """.trimIndent(),
) { click("button") }
```

The action block also supports `fill`, `pressEnter`, `waitFor` and `javascript`.
Pass the resulting HTML to the usual `htmlDocument` selectors. Run off the UI
thread. Each call creates and closes a fresh QuickJS realm. No filesystem,
network, proxy, cookies or application callbacks are supplied. Inline classic
scripts, DOM events and timers work synchronously. External resources, module
loading, promise job draining, WebAssembly inside the page, navigation and
interactive sessions require the full worker. A script error fails the render.

## Build from a checkout

This is a standalone Gradle build. No new Central publications or runtime
dependencies are added to the existing JVM library. With JDK 25, Node, npm
and Android SDK 37 available, add the following to the consuming build.

```kotlin
// settings.gradle.kts
includeBuild("../skrape.it/browser/dom/portable")

// build.gradle.kts
kotlin.sourceSets.commonMain.dependencies {
    implementation("it.skrape:skrapeit-dom-portable")
}
```

Use Maven Central and Google for dependency resolution. Kotlin/WasmWASI
requires the matching reactor under the import name `quickjs`. The task
`unpackReactor` checks its SHA-256 and extracts it into `build/wasi`.
Use `wasmtime run --preload quickjs=build/wasi/quickjs.wasm app.wasm`.

From the skrape.it root on Apple Silicon with Xcode, run

```sh
./gradlew -p browser/dom/portable jvmTest jsNodeTest wasmJsNodeTest wasmWasiWasmtimeTest \
  macosArm64Test iosSimulatorArm64Test assembleAndroidMain linkNativeTests
```

The matrix includes JVM, Android, JS, WasmJS, WasmWASI, macOS ARM64,
Linux x64 and ARM64, MinGW x64, iOS ARM64, simulator ARM64 and x64,
tvOS ARM64 and simulator ARM64, watchOS ARM64, device ARM64 and simulator
ARM64. Linking verifies compatibility and does not execute foreign binaries.

## How it works

The host subproject compiles the existing Kotlin document implementation
to JavaScript. The same locked esbuild tool used by the native worker
bundles it with the page APIs. The resulting program runs inside QuickJS
on each target, including WASI without a JS host. The host and the page
share a VM in this variant. A fresh realm resets state but provides no OS sandbox.

If redistributing the embedded runtime, retain the [library license](../../../LICENSE),
[parser notices](../../../html-parser/src/commonMain/resources/META-INF/skrapeit-html-parser/THIRD-PARTY-NOTICES.txt),
Kotlin runtime license and target-specific QuickJS notices. The WASI SDK includes
its own `NOTICES.txt`.
