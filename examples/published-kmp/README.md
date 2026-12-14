# Published Kotlin Multiplatform consumer

This standalone project builds against the published `it.skrape:skrapeit` artifact. It keeps both the parser and the suspending HTTP call in `commonMain`. The tests use a local HTTP server and exercise `it.skrape:skrapeit-browser-remote` on every target.

On an Apple Silicon Mac with JDK 17, JDK 25, Xcode with an iOS simulator runtime, Android SDK 37 and Chrome, run these commands from the repository root:

```sh
./gradlew publishToMavenLocal -Dmaven.repo.local="$PWD/build/maven-smoke-test"
python3 examples/published-kmp/verify-publication.py build/maven-smoke-test 2.0.0-SNAPSHOT
python3 examples/published-kmp/serve-fixture.py
```

In another terminal:

```sh
./gradlew -p examples/published-kmp jvmTest testAndroidHostTest \
  linkDebugFrameworkIosArm64 iosSimulatorArm64Test jsNodeTest jsBrowserTest
```

Set `ANDROID_HOME`, `DEVELOPER_DIR` or `CHROME_BIN` if those tools are in non-default locations. Use `-PskrapeitRepository=/path/to/repository` and `-PskrapeitVersion=2.0.0` to test a different publication. The Android emulator runs the [Android example](../android) against the same staged artifacts in CI.
