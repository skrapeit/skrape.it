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
use macOS with Xcode and an Apple Silicon iOS simulator. For the standalone parser and Markdown,
also install the tvOS and watchOS simulator runtimes in Xcode. With either missing, Gradle still links
that test binary and skips running it. Run `:html-parser:linuxX64Test :markdown:linuxX64Test` on Linux
and `:html-parser:mingwX64Test :markdown:mingwX64Test` on Windows. WasmJS tests use Node and WASI tests use Wasmtime.
Kotlin/JS runs tests in Node and Chrome, with JS tooling dependencies pinned in the Yarn lockfile.

WireMock runs on loopback with dynamic ports and starts only when a test uses it.
The HTTPBin tests for POST bodies and basic authentication still require Docker.

Detekt uses 2.0.0-alpha.8 because the 1.x series does not support the new Kotlin toolchain.

The full Ubuntu CI test run enforces at least 80% line coverage. Both Ubuntu JDKs
run the DOM contracts with the staged renderer. The JDK 25 build supplies the
aggregate Kover report for pull requests and Codecov. To reproduce it on a supported
Mac, run `./gradlew -p browser/dom/worker bundleWorkers`, then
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
combines all published modules. Each module ships its complete Dokka reference once at
`it.skrape:<module>:<version>:javadoc@jar`. Each KMP target retains its sources and a
[Central-compatible](https://central.sonatype.org/publish/requirements/#supply-javadoc-and-sources)
Javadoc JAR containing `index.html` and `README.md` with the exact reference coordinates.
JVM-only adapters retain their full documentation. The publication verifier checks these
archives, licenses and Android API 26 manifests and reports unsigned sizes.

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

The 18 release modules and the snapshot-only Markdown and Blood Browser modules enable
[Kotlin ABI validation](https://kotlinlang.org/docs/gradle-binary-compatibility-validation.html)
through the two library conventions. The twelve multiplatform modules in a snapshot build track separate JVM
and Android signatures plus a KLIB dump covering JS and Native. The parser, DSL and Markdown also include Wasm.
Seven JVM adapters and integrations track JVM signatures in releases, eight in snapshots. The aggregate artifact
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
builds a minified release and tests parsing and HTTP on API 26 and 36 emulators in CI.
The [published KMP consumer](examples/published-kmp/README.md) runs against the same staged
publication and checks JVM, Android host tests, iOS and Kotlin/JS.

### Publication checks in CI

On pull requests to master, the Ubuntu `scope` job compares the merge commit with
its first parent. Only [known documentation paths](tools/automation/src/main/kotlin/Scope.kt)
and the two browser comparison tables qualify for the shorter check.
Run `./gradlew -p tools/automation checkReports` to check local links in tracked
Markdown and verify completeness, expected outcomes and statistics in the tables.
Reproducing the measurements still requires the raw reports. Run the CI unit
tests with `./gradlew -p tools/automation test`.

Other changes, including packaged Markdown, fixtures and mixed diffs, take the
full path. Manual rehearsals always take that path. Windows builds on both JDKs
and a JDK 25 parser and browser test run on Ubuntu start independently of the Mac.
The full Ubuntu builds still wait for the staged workers and measure coverage.
Changes to the library build workflow exercise `HistoryTest`
on Ubuntu. The CLI preview still tests the archive on both hosts when packaging
inputs change.

`staged_publications` builds the complete Maven repository on macOS, verifies its
contents and uploads `staged-maven-repository`. All consumer jobs download this artifact
from the same workflow run. They can start as soon as the upload finishes.

- `published_consumer (ios)` links the device framework and runs simulator tests with
  Xcode. It reuses that runner for Playwright, CDP, Lightpanda and Moli. The hosted
  Ubuntu runner cannot launch the downloaded Chromium Headless Shell with sandboxing enabled.
- `published_consumer (portable)` runs JVM, Android host, Node.js and Chrome tests on Linux.
- `maven_consumer`, `android` and `playwright_container` check the Java 17 POM, the two
  emulator versions and the isolated container independently.

If GitHub explicitly reports that a hosted Mac never picked up a job, the
[retry workflow](.github/workflows/retry-macos.yml) can retry that job and its
dependants once on a current, same-repository PR. It checks for required
artifacts first. It leaves test failures, cancellations by users, superseded
runs and release workflows alone.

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

### Publishing conventions

The root and automation builds include [build-logic](build-logic/settings.gradle.kts).
Library modules use [conventions](build-logic/conventions/src/main/kotlin) for
Kotlin, Android, Maven coordinates and target documentation. The lightweight
[publishing plugins](build-logic/publishing/src/main/kotlin) register local packaging
and verification tasks in [tools/automation](tools/automation/build.gradle.kts)
and its [CLI release project](cli/release/build.gradle.kts). The CLI app and
library consumers do not resolve the release tools.

```sh
./gradlew -p build-logic :publishing:check
./gradlew -p tools/automation test checkReports
./gradlew -p tools/automation :distribution:tasks --group distribution
```

Keep credentialed uploads separate from Gradle. Central receives the verified
bundle, the [tap](cli/release/README.md) receives the attested formula and
[npm staging](cli/release/agents/README.md#publish-the-npm-preview) uses the
three reviewed tarballs. No packaging task changes a public registry.

### Rehearse a release

Use the exact intended version for the worker build, staged repository and consumers.
Development and release builds use `it.skrape:quickjs-ng-kt:0.18.0-3` from Maven Central.
To rehearse a wrapper upgrade locally, set `ORG_GRADLE_PROJECT_quickJsRepository`
to the absolute path of the wrapper's verified `build/stable` directory. Release CI uses
Central. The pins for all three SDKs are checked in both cases.

```sh
version=2.0.0-rc.3
repo="$PWD/build/rehearsal/$version"
./gradlew -p browser/dom/worker bundleWorkers "-PVERSION_NAME=$version"
./gradlew checkKotlinAbi publishToMavenLocal "-PVERSION_NAME=$version" "-Dmaven.repo.local=$repo"
./gradlew :verification:verifyPublication :verification:verifyReturnValues \
  "-PskrapeitRepository=$repo" "-PskrapeitVersion=$version"
./gradlew -p docs/2.0/quickstart run --args=sample \
  "-PskrapeitRepository=$repo" "-PskrapeitVersion=$version"
```

On GitHub, run **CI** on `master` with both `candidate_version` and the full
`candidate_commit` SHA. Leave both blank for an ordinary snapshot check. Manual CI
does not publish or tag anything. The run named `Rehearse <version> at <sha>` stages a single
repository for all [consumer jobs](#publication-checks-in-ci). Review the test results,
the staging summary and [migration guide](docs/2.0/migration.md). An earlier
[rc.1 report](https://github.com/skrapeit/skrape.it/issues/315) illustrates the review.

### Check the signing key without publishing

Run [Check Maven signing](.github/workflows/check-signing.yml) on `master`.
It signs a run-specific test message in the isolated `tools/signing-check` build using the Gradle wrapper
and the three signing secrets. A separate step verifies the signature against
the published key and pinned primary fingerprint. The workflow has no Central
credentials and uploads no files. After changing a key or its ID, repeat the
check before releasing. An encryption-only subkey cannot sign a release.

### Verify the signed Central upload offline

The [release workflow](.github/workflows/release.yml) signs one fresh Maven repository.
`verifyReleasePublication` checks the same publication model as `verifyPublication` and
records the SHA-256 of every expected file and detached signature. The
[bundle check](tools/automation/src/main/kotlin/CentralBundle.kt) omits artifact-level
`maven-metadata-local.xml`, rejects other extra, missing or changed files, and generates
only the [required MD5 and SHA-1 sidecars](https://central.sonatype.org/publish/requirements/)
for payloads. Each payload adds four ZIP entries including its signature.
The job summary reports the verified ZIP count. Compare it with the remaining
[monthly organization allowance](https://central.sonatype.org/publish/maven-central-publishing-limits/).
GnuPG checks the files read
back from the ZIP against the expected primary fingerprint. The upload step has no
signing key. It checks the ZIP digest again and sends those exact bytes once.
Only a matching `PUBLISHED` deployment allows tagging. After an interrupted upload,
check the deployment in Central before retrying.

Run the failure cases without credentials or network access.

```sh
./gradlew -p tools/automation test --tests '*CentralTest'
```

For a full rehearsal on macOS, use the same worker build as above, JDK 25 and
GnuPG. Run the following in a subshell with a disposable
key. The temporary directory contains the test key and can be discarded after review.
Only the release workflow uploads a bundle.

```sh
(
  set -eu
  export RUNNER_TEMP="$(mktemp -d)" RELEASE_VERSION=2.0.0-rc.3
  export GNUPGHOME="$RUNNER_TEMP/keys" GITHUB_STEP_SUMMARY="$RUNNER_TEMP/summary"
  mkdir -m 700 "$GNUPGHOME"
  gpg --batch --pinentry-mode loopback --passphrase '' --quick-generate-key \
    'Local rehearsal <test@example.invalid>' rsa2048 sign 1d
  gpg --armor --export > "$RUNNER_TEMP/test.asc"
  export SIGNER="$(gpg --with-colons --list-keys | awk -F: '$1=="fpr"{print $10;exit}')"
  repo="$RUNNER_TEMP/skrapeit-release-repository"
  ORG_GRADLE_PROJECT_signingInMemoryKey="$(gpg --batch --armor --export-secret-keys)" \
  ORG_GRADLE_PROJECT_signingInMemoryKeyPassword='' \
    ./gradlew --no-daemon publishToMavenLocal "-PVERSION_NAME=$RELEASE_VERSION" \
      "-Dmaven.repo.local=$repo" -PsignAllPublications=true --no-configuration-cache
  ./gradlew :verification:verifyReleasePublication "-PskrapeitRepository=$repo" \
    "-PskrapeitVersion=$RELEASE_VERSION"
  PUBLIC_KEY="$RUNNER_TEMP/test.asc" ./gradlew -p tools/automation prepareCentral
  cat "$GITHUB_STEP_SUMMARY"
  echo "$RUNNER_TEMP"
)
```

### Publish a candidate or final release

1. Confirm the [Central usage](https://central.sonatype.com/publishing/usage?org=skrape)
   allows the upload. The staging counts exclude signatures and checksums. If the KMP
   matrix needs more capacity, [request a limit review](https://central.sonatype.org/publish/maven-central-publishing-limits/)
   with the namespace, publication count, size and release schedule.
2. Run **Release** on `master`. Select `2.0.0-rc.3` or `2.0.0` and supply the full SHA
   of the successful rehearsal. Version increments must also match a rehearsal for the
   resolved version. The workflow verifies every staged signature with GnuPG and
   rechecks the master SHA before upload. A version or commit change needs its own rehearsal.
3. After Central syncs, verify resolution from a clean consumer without a local repository.
   Check the quickstart and the two example downloads. Publish the matching guide.
4. Before final, review feedback on the candidate. Update the [release notes](docs/releases/2.0.0.md),
   user guides and downloadable projects to the final version and repeat the rehearsal.

Until the stable tag, the push workflow publishes `2.0.0-SNAPSHOT`. After the final tag
the next minor snapshot is `2.1.0-SNAPSHOT`.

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

Snapshot publishing uses the Gradle plugin. The release workflow uses the same
signing properties during staging, then maps the two Sonatype token secrets to
`CENTRAL_USERNAME` and `CENTRAL_PASSWORD` only for the verified ZIP upload.

| Existing repository secret | Gradle environment variable |
| --- | --- |
| `ORG_GRADLE_PROJECT_SONATYPEUSERNAME` | `ORG_GRADLE_PROJECT_mavenCentralUsername` |
| `ORG_GRADLE_PROJECT_SONATYPEPASSWORD` | `ORG_GRADLE_PROJECT_mavenCentralPassword` |
| `ORG_GRADLE_PROJECT_SIGNINGKEY` | `ORG_GRADLE_PROJECT_signingInMemoryKey` |
| `ORG_GRADLE_PROJECT_SIGNINGKEYID` | `ORG_GRADLE_PROJECT_signingInMemoryKeyId` |
| `ORG_GRADLE_PROJECT_SIGNINGPASSWORD` | `ORG_GRADLE_PROJECT_signingInMemoryKeyPassword` |

The Sonatype username/password secrets must contain a **Central Portal user token**. Legacy
OSSRH tokens do not work with the Central Portal. Use an ASCII-armored signing key and passphrase.
Set the signing key ID to the signing-capable primary or a signing subkey. The check requires an explicit ID.
For a [signing subkey](https://docs.gradle.org/current/userguide/signing_plugin.html#sec:in-memory-keys),
set its ID and confirm that the published key lists signing capability (`S`).
The release workflow pins the primary fingerprint. On rotation, set the repository variable
`SIGNING_KEY_FINGERPRINT` to the new public primary fingerprint and publish the public
key before releasing. Local publishing uses the Gradle environment variables in the right column
or the corresponding properties in `~/.gradle/gradle.properties`.

The `it.skrape` namespace must be available in the Central Portal, with snapshots enabled.
Snapshots use `https://central.sonatype.com/repository/maven-snapshots/`. Until 2.0.0, CI publishes
`2.0.0-SNAPSHOT`. The CI job summary shows the version actually published. Consumer tests resolve
locally staged artifacts and use local HTTP fixtures. For an opt-in experiment with
no change to library artifacts, include `[no snapshot]` in the merge commit to
run the checks without publishing a snapshot.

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
./gradlew -p browser/dom/worker bundleWorkers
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
