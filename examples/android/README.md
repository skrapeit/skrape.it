# skrape{it} Android example

This Jetpack Compose app extracts contributor profiles from a bundled HTML page. Tap
**Parse sample HTML** to run the selector DSL and display the results offline. The example also
verifies the published Android variant in an R8-optimized build. The [profile extractor](app/src/main/java/it/skrape/skrapeitexample/SampleProfiles.kt)
reads one name and role per row with `"#profiles > li" { each(profile) }`.

Use JDK 25, Android SDK Platform 37.2 and an API 36 emulator. The app uses AGP 9.5.3 with built-in
Kotlin, targets Java 17 bytecode and has `minSdk = 26`. Set `ANDROID_HOME` to your SDK
or create `examples/android/local.properties` with `sdk.dir=/absolute/path/to/your/sdk`.

From the repository root:

```shell
bash browser/dom/worker/build.sh
./gradlew publishToMavenLocal -Dmaven.repo.local="$PWD/build/maven-smoke-test"
./gradlew -p examples/android :app:assembleRelease :app:lintRelease
```

The consumer resolves `it.skrape` exclusively from `build/maven-smoke-test`, so it cannot silently
fall back to an old Maven Central release. To use another local publication, pass
`-PskrapeitRepository=/absolute/path/to/repository -PskrapeitVersion=your-version`.

With an emulator running:

```shell
./gradlew -p examples/android :app:connectedReleaseAndroidTest
```

Instrumentation tests cover the bundled page, HTML parsing and suspend-based HTTP fetching.
Two loopback servers verify that the selected HTTP proxy receives the full destination URL
and Basic credentials. A subsequent direct request reaches the origin without those credentials.
HTTP cleartext is allowed only for localhost. The release is
minified and resource-shrunk, and uses the debug signing key to allow installation of this example.
The instrumentation entry point is kept while R8 processes the library code.

For an application using the snapshot, [configure the repository](../../docs/2.0/install.md) and add the dependency.

```kotlin
android {
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("it.skrape:skrapeit:2.0.0-SNAPSHOT")
}
```

Declare `android.permission.INTERNET` in the manifest and call `skrape(HttpFetcher)` from a coroutine.
