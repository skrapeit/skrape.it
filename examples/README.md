# skrape{it} examples

[Read five Hacker News stories](../docs/2.0/README.md) from a terminal with JDK 17 installed.
Run from the repository root. Add `--args=sample` for saved HTML.

```sh
./gradlew -p docs/2.0/quickstart run
```

## Pick a project

[All recipes](../docs/2.0/recipes.md) · [Price monitoring](../docs/2.0/recipes/prices.md) · [Job aggregation](../docs/2.0/recipes/jobs.md) · [Share code across phones](../docs/2.0/recipes/mobile.md) · [A scheduled API](../docs/2.0/recipes/feedapi.md)

## More examples

- [skrape{it} Browser](../docs/2.0/recipes/javascript.md) clicks through a cinema schedule and filters sold-out shows.
- [Chromium service](playwright-jvm/README.md) runs browser actions locally or behind a Remote endpoint.
- [Migration](../docs/2.0/migration.md) compares 1.x with the current DSL.
- [Published multiplatform consumer](published-kmp) uses skrape{it} from `commonMain`. Its tests parse HTML and fetch a loopback fixture on JVM, iOS Simulator, Kotlin/JS Node and browser. It also builds the Android consumer code and the iOS device framework.
- [Android app](android) consumes the published Android library in a Jetpack Compose app. Its instrumentation tests exercise the minified release against loopback fixtures.
- [Scraping](scraping) uses coroutines to fetch Kotlin Weekly issues concurrently, collects
  every anchor with `links` and applies `distinct()` to the text and URL pairs across issues.

## Test a local publication

Use JDK 25 for the library build. Have the Android SDK and Platform 37 installed. Use a Mac
with Xcode to produce and test the Apple artifacts. From the repository root, stage publications:

```shell
./gradlew -p browser/dom/worker bundleWorkers
./gradlew publishToMavenLocal -Dmaven.repo.local="$PWD/build/maven-smoke-test"
```

In a separate terminal, start the HTTP fixture from the repository root:

```shell
./gradlew :verification:run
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
