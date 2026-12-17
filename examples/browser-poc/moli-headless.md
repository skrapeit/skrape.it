# Moli Headless preview, 17 December 2026

One Gradle dependency worked for **local rendering with one CSS wait** on
the JVM, Android, iOS and Node in a prototype. Browser JavaScript needed a
renderer endpoint. Keep Moli opt-in while the mobile builds are previews.
The [published Moli adapter](../../browser/moli/README.md) in skrape{it}
2.0.0-rc.2 supports the JVM.

## What the consumer needed

The experiment published a Kotlin 2.5.0 module to a local Maven repository.
Separate consumer builds resolved it by coordinates with the producer projects
excluded. JVM, Android and iOS used the same Kotlin call, `skrape(moli())`.
The JavaScript build selected local execution under Node and an explicit
same-origin endpoint in the browser. The factory name is experimental.

| Target | Observed result | What the adapter supplied |
| --- | --- | --- |
| macOS ARM64, Java 17 | The published JVM dependency alone worked. The first render took 10.1 s and the next took 177 ms. | Existing SHA-256 verified Moli 1.1.31 download and executable cache. |
| Ubuntu 26.04 x86-64, Temurin 21 JRE | The same application worked as a non-root user in an unmodified container on an ARM64 Mac. First render 6.3 s, next 732 ms. | The image already had glibc, libstdc++, fontconfig and their dependencies. Minimal images and musl need separate evaluation. |
| Windows | The [upstream skrape{it} JVM 17 CI job](https://github.com/skrapeit/skrape.it/actions/runs/49942871047/job/153935114073#step:7:1) passed the existing Moli fixtures. | The new prototype was not run on Windows. |
| Android API 36 ARM64 emulator | All seven checks passed in an R8-minified APK. The manifest merge failed for a consumer with minSdk 26. | An AAR containing a JNI bridge, Moli and libc++ for arm64-v8a and x86_64, the Internet permission, automatic cache selection and a temporary PEM file. |
| iOS 18.3 ARM64 simulator | All seven checks passed with both static and dynamic Kotlin frameworks in a Swift app. The ARM64 device framework linked. | Kotlin/Native cinterop packaged each static library in its target KLIB and supplied its linker options. The app did not add Moli to Xcode. |
| Kotlin/JS on Node 24, macOS ARM64 | The first local render downloaded Moli into an empty cache. A second render reused it. | A prototype used Node built-ins, the pinned archive checksum and macOS tar. Other Node platforms remain untested. |
| Kotlin/JS in Ardia | The remote test passed twice using a loopback, same-origin route to a JVM renderer. | The [remote backend](../../browser/remote/README.md) still requires a server. The renderer token stayed on the server. |

These are individual measurements, including a 120 ms page timer in the JVM
cold-start comparison. The first call needs download access and an executable
cache. The mobile app contains the engine at build time. The two-ABI AAR was
95 MiB and the universal Android release APK was 259 MiB. The iOS cinterop
KLIB was about 85 MiB per target. These figures measure different artifacts
and do not predict store download sizes.

## What ran

The [three linked previews](https://github.com/skrapeit/skrape.it/discussions/281#discussioncomment-20472396)
were built from [1cea967](https://github.com/lexmount/moli/tree/1cea967fb8b5d0d797d305cead868a32a771bf57/moli-headless).
The test verified the GitHub artifact digests and packaged checksums and used
the supplied ABI 2 headers. The Android x86_64 libraries were packaged only.
Physical iPhones and Android devices were not exercised.

1. Follow a local redirect to HTTP 418, preserve two separate Set-Cookie lines
   and their cookie names, then read Unicode text inserted by a delayed module
   using fetch and a CSS wait.
2. Handle HTTP 204 as a navigation error, as specified by the embedded API.
3. Time out on a missing selector with a 500 ms budget.
4. Cancel a stalled navigation after 350 ms. Both mobile runs returned in
   under 400 ms. The binding mapped result code 3 to coroutine cancellation
   and waited for the worker before destroying the native job.
5. Render again after cancellation.
6. Render four pages concurrently.
7. Fetch https://example.org/ with certificate verification enabled.

The JVM passed six of these seven checks. Both CLI 1.1.31 and 1.1.32
returned status 204 with an empty HTML document. ABI 2 reported a navigation
error. Define a shared outcome before promising identical behavior.
The JS runs covered the redirect, 418, duplicate headers and delayed DOM.

Android HTTPS failed with curl error 60 without a CA file. Exporting the
default Android trust manager's accepted issuers to a temporary PEM file
fixed this test. That experiment does not establish parity with per-domain
app trust policies. iOS simulator HTTPS worked with the default settings.

In the [desktop comparison](README.md#compare-moli-through-cdp-and-fetch),
Moli over CDP passed all seven scenarios. Fetch passed four and rejected the
three interactive sequences. The embedded API can run page JavaScript and
wait for a selector. It lacks commands for caller-supplied scripts, form
input, clicks, key presses and multiple waits.

## Before recommending Moli by default

- Request stable, versioned mobile archives with matching headers and checksums.
  The linked Actions downloads require authentication and expire. A release
  build should package these once for consumers.
- Verify the API 28 minimum on a device and ask for platform trust integration. Test with
  another native library that also ships libc++ and measure per-ABI app size.
- Agree on HTTP 204 behavior and the action contract. Keep interactive
  engines available for workflows that need more than a single wait.
- Test physical iOS devices, the other Android ABI and Node on Linux and
  Windows. Browser applications must explicitly select a renderer they trust.
