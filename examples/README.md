# skrape{it} examples

- [Published multiplatform consumer](published-kmp) uses skrape{it} from `commonMain`. Its tests parse HTML and fetch a loopback fixture on JVM, iOS Simulator, Kotlin/JS Node and browser. It also builds the Android consumer code and the iOS device framework.
- [Android app](android) consumes the published Android library in a Jetpack Compose app. Its instrumentation tests exercise the minified release against loopback fixtures.
- [Scraping](scraping) uses coroutines to fetch Kotlin Weekly issues concurrently and extract matching links.
- [Historical prerelease example](use-pre-release-version) demonstrates an earlier 1.x build. For 2.0.0 snapshots, use the [snapshot repository and version instructions](../README.md#installation).

## Test a local publication

Use JDK 25 for the library build. Have the Android SDK and Platform 37 installed. Use a Mac
with Xcode to produce and test the Apple artifacts. From the repository root, stage publications:

```shell
./gradlew publishToMavenLocal -Dmaven.repo.local="$PWD/build/maven-smoke-test"
```

In a separate terminal, start the HTTP fixture from the repository root:

```shell
python3 examples/published-kmp/serve-fixture.py
```

Run the consumer tasks for the platforms available on your machine:

```shell
./gradlew -p examples/published-kmp jvmTest jsNodeTest
./gradlew -p examples/published-kmp jsBrowserTest
./gradlew -p examples/published-kmp compileAndroidMain linkDebugFrameworkIosArm64 iosSimulatorArm64Test
```

Set `CHROME_BIN` to a Chrome or Chromium executable for the browser test. The consumer resolves
`it.skrape` from the staged repository. To use a different local publication, pass
`-PskrapeitRepository=/absolute/path/to/repository -PskrapeitVersion=your-version`.
For the Android emulator smoke tests, see the [Android example instructions](android/README.md).
