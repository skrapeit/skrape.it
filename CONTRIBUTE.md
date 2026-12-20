# How-To

### run all tests

```shell
./gradlew clean check
```

Use JDK 25 to run Gradle. Kotlin 2.5.0 compiles with a JDK 25 toolchain and targets Java 17
bytecode. Java `--release=17` and Kotlin `-Xjdk-release=17` also prevent accidental use of newer
JDK APIs. CI runs the tests on both JDK 17 and 25 on Ubuntu and Windows. To select the test JVM
locally, run `./gradlew check -PtestJavaVersion=17` (the default is 25).

Install the Android compile SDK for the Android target. To run the full target matrix locally,
use macOS with Xcode and an Apple Silicon iOS simulator. For the standalone parser, also
install the tvOS and watchOS simulator runtimes in Xcode. With either missing, Gradle still links
that test binary and skips running it. Run `:html-parser:linuxX64Test` on Linux and
`:html-parser:mingwX64Test` on Windows. WasmJS tests use Node and WASI tests use Wasmtime. Kotlin/JS runs tests in Node and
Chrome, with JS tooling dependencies pinned in the Yarn lockfile.

WireMock runs on loopback with dynamic ports and starts only when a test uses it.
The HTTPBin tests for POST bodies and basic authentication still require Docker.

Detekt uses 2.0.0-alpha.8 because the 1.x series does not support the new Kotlin toolchain.

The full Ubuntu CI test run enforces at least 80% line coverage. Both Ubuntu JDKs
run the DOM contracts with the staged renderer. The JDK 25 build supplies the
aggregate Kover report for pull requests and Codecov. To reproduce it on a supported
Mac, run `bash browser/dom/worker/build.sh`, then
`./gradlew :html-parser:parserConformance build -PdomTests=true` with Node.js available.
Kover measures JVM code, including the host and shared protocol. The separate
native worker and Chromium comparison suites also run on macOS.

Windows CI still builds, tests
and generates documentation, but reports coverage violations as warnings because Docker-backed
tests are disabled on Windows. To use the same coverage behavior locally, pass
`-Pkover.verify.warn=true` to Gradle.

### generate API documentation

```shell
./gradlew dokkaGenerate
```

Dokka 2 generates Kotlin HTML documentation. The root documentation at `build/dokka/html/index.html`
combines all published modules. Maven publications include sources and this HTML documentation
in their `-sources.jar` and `-javadoc.jar` artifacts, respectively.

Shared production code lives in `commonMain`. Use `commonTest` for portable behavior and
`jvmTest` for tests that require the JVM or Docker. The optional HtmlUnit renderer
and framework integrations are tested separately from the main artifact.

Use [Strikt](https://strikt.io/) for assertions in JVM and Android tests. Keep JUnit for
test discovery, parameterization and lifecycle hooks. For example, write
`expectThat(navigation.status).isEqualTo(200)` or `expectThrows<BrowserTimeout> { backend.render(request) }`.
Detekt flags JUnit and `kotlin.test` assertion imports in the JVM test source sets it checks.
Use `kotlin.test` assertions in `commonTest` and on non-JVM targets because Strikt is JVM-only.
Keep portable tests in `commonTest` so they also run on iOS and JavaScript.

### Choosing HTML fixtures and assertions

Choose the smallest input that reproduces the behaviour. Keep malformed HTML,
whitespace, entities, namespace declarations and parser regressions literal.
For repeated valid markup, a local `kotlinx.html` builder with `prettyPrint = false`
can express variations once. Keep the dependency in the tests that use it.

For browser tests, check what a scraper can select. A substring in the response
can come from an inline script even if the script removed the element.

```kotlin
page.htmlDocument {
    titleText toBe "Catalog"
    findSingle("main > h1") toHaveInnerHtml { b { +"New arrivals" } }
}
```

Use `wholeText` when whitespace matters and `toMatchHtml` when the selected tag
and its attributes are part of the contract. Keep exact string checks for wire
formats and serialization. Test the parser and the matchers with independent
expectations so an error in a shared code path cannot make both sides agree.

In domBrowser, use `LocalPage.visitScript` for one classic script. Keep script
boundaries and surrounding markup explicit when they affect execution. Put long
standalone pages in the module's test resources. Share a scenario through
[browser-fixtures](https://github.com/skrape-it/browser-fixtures) when multiple
projects need the same page. Keep browser actions and assertions with the caller.

### Reviewing public API changes

All 18 published modules enable [Kotlin ABI validation](https://kotlinlang.org/docs/gradle-binary-compatibility-validation.html)
through the two library conventions. The eleven multiplatform modules each track separate JVM
and Android signatures plus a KLIB dump covering JS and Native. The standalone parser and DSL also include Wasm.
The seven JVM adapters and integrations each track JVM signatures. The aggregate artifact
has a baseline of its own. Examples, test utilities and integration test projects have none.

Run `./gradlew checkKotlinAbi` to compare compiled public signatures with the versioned
`api/` files in each module. CI runs this alongside staging on macOS, where all targets
compile. On other hosts Kotlin may infer unsupported targets. Use the complete macOS run
before accepting an update. The dumps describe compiler outputs, including public inline
dependencies. They do not verify final packaging, every Kotlin source change (such as
named arguments), runtime behavior or the Swift interface. The independent Gradle, Maven
and Android samples compile representative source against staged artifacts. They also
exercise JVM, Android, JS and iOS, including linking the device framework. Review source
changes and any exported Swift interface separately.

When a signature diff is intentional, first check existing call sites and migration impact.
Run `./gradlew updateKotlinAbi` on macOS, inspect every changed declaration with
`git diff` and include new files under `api/` as well. Commit the reviewed dumps with
the implementation, consumer tests and migration notes. Rerun `./gradlew checkKotlinAbi`.
CI only compares the dumps. Regenerating a baseline does not make a breaking change safe.

### local static analysis with qodana

```shell
docker run --rm -it -v $(pwd)/:/data/project/ -v $(pwd)/qodana/results:/data/results/ -p 8080:8080 jetbrains/qodana-jvm:latest --show-report
```

## Maintenance
### verify Android compatibility

The [Android consumer](examples/android/README.md) resolves locally published Maven artifacts,
builds a minified release and tests parsing and HTTP on API 28 and 36 emulators in CI.
The [published KMP consumer](examples/published-kmp/README.md) runs against the same staged
publication and checks JVM, Android host tests, iOS and Kotlin/JS.

### Publication checks in CI

`staged_publications` builds the complete Maven repository on macOS, verifies its
contents and uploads `staged-maven-repository`. All consumer jobs download this artifact
from the same workflow run. They can start as soon as the upload finishes.

- `published_consumer (ios)` links the device framework and runs simulator tests with
  Xcode. It reuses that runner for Playwright, CDP, Lightpanda and Moli. The hosted
  Ubuntu runner cannot launch the downloaded Chromium Headless Shell with sandboxing enabled.
- `published_consumer (portable)` runs JVM, Android host, Node.js and Chrome tests on Linux.
- `maven_consumer`, `android` and `playwright_container` check the Java 17 POM, the two
  emulator versions and the isolated container independently.

For a transient consumer failure, re-run the failed job in the original Actions run
while its artifact is available. If staging failed or the artifact expired, re-run
staging and its dependent jobs. Snapshot publication waits for all these checks.

### check if all dependencies are up-to-date

```shell
./gradlew dependencyUpdates
```

### auto bump all dependencies to latest stable versions and build

```shell
./gradlew versionCatalogUpdate
./gradlew build dokkaGenerate
```

## Release

### Rehearse 2.0.0-rc.2

After reviewing the intended commit on `master`, copy its full SHA. In **CI**, choose
**Run workflow** on `master` and enter that SHA in `candidate_commit`. An empty field
runs the ordinary snapshot checks. The candidate run verifies the checkout and exact
version before staging. Its separate concurrency group keeps the regular push build running.
Manual CI never tags a commit or uploads to Maven Central.

Check the run named `Rehearse 2.0.0-rc.2 at <sha>` and the staging summary. The isolated
repository contains `it.skrape:skrapeit:2.0.0-rc.2`, `it.skrape:skrapeit-jvm:2.0.0-rc.2`
and all module variants at the same version. The regular CI checks use that repository
for the JVM quickstart, Gradle and Maven consumers, Android R8 app and emulators,
iOS device link and simulator, Node.js, Chrome, HtmlUnit, Remote and Playwright.
Record the SHA, run URL, results and remaining blockers in [#315](https://github.com/skrapeit/skrape.it/issues/315).
If master advances, run the rehearsal again for the new commit.

Publishing a candidate requires a separate decision. Only then select **Release**,
choose the exact `2.0.0-rc.2` option and supply the same SHA. The release workflow
checks the matching successful manual CI run, stages again, publishes and tags the
selected commit. Use the exact version so the intended release is independent of tag order.

While 2.0.0 is a release candidate, keep publishing `2.0.0-SNAPSHOT`. With
`2.0.0-rc.1` as the previous tag, the `rc` increment gives `2.0.0-rc.2`, `stable` gives
`2.0.0` and `minor` gives `2.1.0`. After the final release, the next minor snapshot
is `2.1.0-SNAPSHOT`.

### Publish the final release

Review the [recorded candidate results](https://github.com/skrapeit/skrape.it/issues/315)
and resolve any blockers before deciding to publish the final release. This is a manual
review, including when using the `stable` increment after an RC. Only the exact candidate
publication enforces the matching rehearsal and checks the current master SHA automatically.

Run the **Release** GitHub Actions workflow on `master` and select `2.0.0` for the first
multiplatform release. Later releases can derive their version from conventional commits or use a
selected release type. The workflow requires successful CI for the selected commit, stages the
exact version for validation, publishes every target from macOS, and tags the published commit.

Local builds default to `2.0.0-SNAPSHOT`. Set `-PVERSION_NAME` to stage a particular version.

The root artifact is `it.skrape:skrapeit`. Published subprojects use the full Gradle path with
hyphens, so `:fetcher:async` becomes `skrapeit-fetcher-async` and `:extension:ktor` becomes
`skrapeit-extension-ktor`. Keep optional dependencies in their own modules, such as
`:assertions:kotlinx-html`. Update the [publication checks](tools/verification/src/main/kotlin/it/skrape/verification/Publication.kt)
when adding a published module.

For parser changes, run `./gradlew :html-parser:parserConformance` with Node.js available.
The [conformance guide](tools/parser-conformance/README.md) describes the pinned inputs.
After locally staging all targets, run `./gradlew :verification:verifyPublication :verification:verifyReturnValues`.
The checks default to `build/maven-smoke-test` and `VERSION_NAME`. Set `-PskrapeitRepository`
and `-PskrapeitVersion` to verify a different repository or version.

Publishing keeps using the existing GitHub repository secrets. The workflows map them to the
property names expected by the Maven Central publishing plugin:

| Existing repository secret | Gradle environment variable |
| --- | --- |
| `ORG_GRADLE_PROJECT_SONATYPEUSERNAME` | `ORG_GRADLE_PROJECT_mavenCentralUsername` |
| `ORG_GRADLE_PROJECT_SONATYPEPASSWORD` | `ORG_GRADLE_PROJECT_mavenCentralPassword` |
| `ORG_GRADLE_PROJECT_SIGNINGKEY` | `ORG_GRADLE_PROJECT_signingInMemoryKey` |
| `ORG_GRADLE_PROJECT_SIGNINGKEYID` | `ORG_GRADLE_PROJECT_signingInMemoryKeyId` |
| `ORG_GRADLE_PROJECT_SIGNINGPASSWORD` | `ORG_GRADLE_PROJECT_signingInMemoryKeyPassword` |

The Sonatype username/password secrets must contain a **Central Portal user token**. Legacy
OSSRH tokens do not work with the Central Portal; replace their values in the same existing
secrets if necessary. The existing ASCII-armored private signing key and its password are reused;
the signing subkey ID is optional. Local publishing uses the Gradle environment variables in the
right column (or the corresponding properties in `~/.gradle/gradle.properties`).

The `it.skrape` namespace must be available in the Central Portal, with snapshots enabled.
Snapshots use `https://central.sonatype.com/repository/maven-snapshots/`. Until 2.0.0, CI publishes
`2.0.0-SNAPSHOT`. The CI job summary shows the version actually published. Consumer tests resolve
locally staged artifacts and use local HTTP fixtures.

### publish to Maven Central:

```shell
./gradlew publishToMavenCentral -PVERSION_NAME=2.0.0 -PsignAllPublications=true
```

### publish a snapshot to Maven Central:

```shell
./gradlew publishToMavenCentral -PVERSION_NAME=2.0.0-SNAPSHOT -PsignAllPublications=true
```

### install project into local maven repository

Staging **all** publications includes the [DOM browser](browser/dom/README.md).
Build its native resources on Apple Silicon with Node.js and npm available. The normal library build
and tests with injected renderers run without the executables. The native tests also run
[TodoMVC, Chart.js and xxhash-wasm](browser/dom/reference.md#adapters-and-testing).
To cache their SHA-256-verified fixtures before going offline, run
`./gradlew :browser:dom:prepareTodoMvc :browser:dom:prepareChartJs :browser:dom:prepareXxHash`.
The opt-in JVM tests also use the [browser-fixtures](https://github.com/skrape-it/browser-fixtures)
JAR from GitHub Releases. Run the following tests once online to warm the dependency cache.

```shell
bash browser/dom/worker/build.sh
./gradlew :browser:dom:jvmTest -PdomTests=true
```

```shell
./gradlew clean publishToMavenLocal
```

To inspect publications without modifying your normal Maven cache:

```shell
./gradlew publishToMavenLocal -Dmaven.repo.local="$PWD/build/maven-smoke-test"
```

### update gradle wrapper

```shell
./gradlew wrapper --gradle-version 9.9.4
./gradlew -p examples/android wrapper --gradle-version 9.9.4
```
