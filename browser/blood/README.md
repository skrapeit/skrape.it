# Managed Blood Browser preview

Use `BloodBrowserBackend()` on an isolated Linux ARM64 host to provision a
specific Blood Browser version for JVM jobs. The optional module delegates
actions and navigation to [direct CDP](../cdp/README.md#try-a-supplied-blood-browser-executable)
over a private pipe. Adding it leaves the default fetcher and domBrowser unchanged.

Configure the [snapshot repository](../../docs/releases/snapshot.md) and keep all
skrape{it} dependencies on the same development version. This adapter is available
in snapshots after 2.0.0-rc.3.

```kotlin
dependencies {
    implementation("it.skrape:skrapeit-browser-blood:2.0.0-SNAPSHOT")
}
```

Pass the local HTTP URL of the [offer fixture](src/test/resources/offer.html) to
`readOffer`. The form handles Enter and updates the price when you select Blue.
The example returns `Kotlin 499`.

```kotlin
import it.skrape.browser.BrowserRequest
import it.skrape.browser.Key
import it.skrape.browser.blood.BloodBrowserBackend
import it.skrape.browser.htmlDocument
import kotlin.time.Duration.Companion.seconds

suspend fun readOffer(localFixture: String): String {
    val browser = BloodBrowserBackend()
    browser.prepare() // Optional. The first render also installs on demand.
    val request = BrowserRequest(localFixture, timeout = 15.seconds).apply {
        actions {
            fill("#query", "Kotlin")
            press(Key.Enter)
            waitFor("#ready")
            click("#blue")
            waitFor("#price[data-variant=blue]")
        }
    }
    return browser.render(request).htmlDocument { findSingle("#price").text }
}
```

## Installation and offline use

- Construction and capability checks never install anything. The first valid
  render or `prepare()` fetches the [0.1.12 Linux ARM64 gzip archive](https://github.com/context-dot-dev/blood-browser/releases/download/v0.1.12/blood-browser-linux-arm64.gz)
  over HTTPS if the cache entry is absent. Allow GitHub release downloads and
  redirects for that step. Browser request headers and proxies apply to page
  traffic only.
- Provisioning has its own five-minute timeout, separate from the page timeout.
  Concurrent installers share a file lock in the version directory. The adapter
  checks sizes and SHA-256 digests for the archive and the decompressed bytes
  before publishing the file with an atomic move. See the [pinned digests and notices](src/main/resources/META-INF/skrapeit-browser-blood/THIRD-PARTY-NOTICES.txt).
  The adapter JAR contains no browser binary.
- `prepare()` verifies the file and returns its path without starting a browser.
  Choose a private `cacheDirectory`, set `SKRAPE_BLOOD_CACHE` or use the default
  `~/.cache/skrape.it/blood`, in that order. The current entry is
  `0.1.12/blood-browser-linux-arm64` beneath that directory.
- To deploy offline, call `prepare()` while connected, then use
  `BloodBrowserBackend(offline = true)` with the same cache. A missing entry fails
  immediately. Page traffic still requires its own network policy. A damaged
  entry fails verification in either mode. Stop jobs, quarantine that entry and
  run `prepare()` again while connected.
- Each managed render copies and verifies the bytes before launching a private
  executable. Allow about 25 MB per concurrent render in a writable, executable
  `java.io.tmpdir`, even offline. A `noexec` temporary mount prevents launch.
  The adapter removes the copy after completion, failure or cancellation.
- If you already distribute a verified executable, use `BloodBrowserBackend(executable = path)`
  or keep `CdpBackend.blood(path)` with just the CDP dependency. A supplied
  path bypasses managed installation and checksum checks. Verify its origin,
  version, platform and digest yourself. A missing or non-executable file fails
  without trying another engine or downloading a replacement.

## Verified host and actions

The adapter targets Java 17+. The real runtime test used Temurin 21, Linux ARM64,
glibc, `/bin/sh`, `libatomic.so.1` and loopback only. Check the [upstream CPU and
library requirements](https://github.com/context-dot-dev/blood-browser/blob/v0.1.12/README.md)
including ARMv8.2 dot-product support and glibc 2.28 or newer. The installer
checks the OS and architecture only. Keep the cache on a filesystem that supports
file locks, executable permissions and atomic moves.

| Scope | Verified behavior |
| --- | --- |
| Linux ARM64, 0.1.12 | Three concurrent preparations with a fresh cache fetched one archive. Offline reuse, form input, Enter, waits and click passed. A damaged file failed before launch. |
| Other hosts, including Linux x64 and macOS ARM64 | Managed installation is unavailable. Requalify any supplied executable and host independently. |
| Shared [CDP qualification](../cdp/README.md#try-a-supplied-blood-browser-executable) | JavaScript, history, status, cookies, headers, action timeouts, cancellation and HTTP proxies with or without authentication. Seven browser scenarios and 13 TodoMVC workflows passed. |
| Unsupported proxy options | SOCKS5, custom CONNECT headers and remote proxy profiles are rejected before installation. |

To repeat the [managed test](src/test/kotlin/it/skrape/browser/blood/BloodLinuxTest.kt)
on this host, prepare the build dependencies and original release archive first.
The test serves both the archive and the page on loopback. Run from the repository
root with JDK 25 for Gradle.

```sh
SKRAPE_BLOOD_ARCHIVE=/absolute/path/to/blood-browser-linux-arm64.gz \
  ./gradlew --offline :browser:blood:test -PbloodBrowserTests=true --tests '*BloodLinuxTest*'
```

Use trusted fixtures in a disposable environment without secrets. Limit CPU,
memory, processes and network access. [Upstream isolation guidance](https://github.com/context-dot-dev/blood-browser/blob/v0.1.12/SECURITY.md)
explains the worker boundary. Cloud or shared-tenant use requires a separate
isolation and egress review.

## Upgrade and rollback

1. Preserve the known-good adapter and its versioned cache. For a new pin,
   review the [release record](src/main/kotlin/it/skrape/browser/blood/BloodRelease.kt),
   both digests, notices and host requirements.
2. Stage matching skrape{it} dependencies. Run `prepare()` in a clean cache and
   repeat the managed test and the linked CDP qualification before switching jobs.
3. To roll back, restore the previous dependency set and its verified cache, or
   supply the previous trusted executable. To return to Chromium, use the direct
   CDP dependency and `CdpBackend(chromiumPath)`.
