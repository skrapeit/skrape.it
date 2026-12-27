# Offline DOM sessions for Kotlin/Native applications

[Issue #439](https://github.com/skrapeit/skrape.it/issues/439) ·
[Desktop rehearsal](0005-desktop-contracts.md) ·
[Runnable consumer](../../examples/published-kmp/contracts/src/nativeMain/kotlin/it/skrape/consumer/Offline.kt)

## Application contract

Use the local `it.skrape:skrapeit-browser-dom:0.0.0-native-contracts` preview
from a desktop Native source set. Package the matching worker as an application
resource. The application owns discovery and provides the bytes and an
independently trusted lowercase SHA-256 digest. The following function
takes those two inputs from your packaging layer.

```kotlin
import it.skrape.browser.dom.DomPageSession
import it.skrape.browser.dom.DomWorker
import it.skrape.core.htmlDocument

suspend fun quantity(image: ByteArray, expectedSha256: String): String {
    val worker = DomWorker(image, expectedSha256)
    val html = """
        <button id="plus">0</button>
        <script>
          let count = 0
          document.querySelector('#plus').onclick = function () {
            this.textContent = String(++count)
          }
        </script>
    """.trimIndent()
    return DomPageSession(worker, html).use { page ->
        page.snapshot { click("#plus") }
        val second = page.snapshot { click("#plus") }
        htmlDocument(second.html).findSingle("#plus").text // 2
    }
}
```

Reuse a verified `DomWorker` across documents. Every session has its own process,
form state, timers and JavaScript realm. Each snapshot applies only its new
actions. Cookies and resource loads are disabled. History changes must keep
the original origin. A full navigation returns `navigation.destination` and
`completedSteps` and closes the session without loading the destination.
The online transport and release qualification are tracked in
[#440](https://github.com/skrapeit/skrape.it/issues/440).

## Packaging and isolation

Run `./gradlew -p browser/dom/worker bundleWorkers` on Apple Silicon using the
[build prerequisites](../../CONTRIBUTE.md). Take the matching executable from
`browser/dom/worker/build/bundle/it/skrape/dom/` and pin its digest from
`SHA256SUMS` in your trusted build. Never accept the digest from the page or
from an untrusted executable's sidecar. Distribute the QuickJS and Polywasm
licenses, third-party and Native notices in that directory, the skrape{it}
license and notices for your application's own dependencies, including
[Okio](https://github.com/square/okio) for SHA-256. The executable is a
separate resource from the published KLIB. Consumers need no special entry
point, JVM, CLI, running server or installed browser.

| Resource | Required host facilities |
| --- | --- |
| `macosArm64` | Apple Silicon with `/usr/bin/sandbox-exec` and executable `/private/tmp` |
| `linuxX64`, `linuxArm64` | glibc 2.34+ for atomic descriptor closure on spawn, seccomp TSYNC, executable `/tmp` |

The host copies and verifies up to 32 MiB of worker bytes once. For each new
document it stages that image in a fresh private directory and spawns the
child with a private socket pair, discarded stderr and a small fixed environment.
The renderer installs its Linux syscall filter or checks the macOS sandbox
before acknowledging the private protocol version. Only then does the parent
unlink the staged image and send document bytes. An incompatible binary,
missing isolation, protocol error, timeout or cancellation fails closed.
There is no in-process fallback or automatic replay. The application must
let the library reap its own children.

Keep sessions in `use`. Explicit close reaps an idle child immediately.
An active exchange checks for cancellation or closure between bounded
polls and reaps its child on exit. Each exchange has a five-second deadline.
A document shares the [wire limits](../../browser/dom/protocol/it/skrape/browser/protocol/WorkerWire.kt)
across batches, including 64 actions, 64 snapshots and 7 MiB of replies.
The JVM and desktop hosts use the same framing, page state and QuickJS runtime.

## Verify locally and in CI

Run both commands from the repository root on Apple Silicon with JDK 25,
Xcode and the Android SDK configured.

```sh
bash tools/verification/check-native-contracts.sh
bash tools/verification/check-native-dom.sh
```

The first command checks the release ABI plus the [two preview declarations](../../tools/verification/dom-desktop.klib.api)
and stages the libraries. The second runs the standalone application against a
real worker, then against test executables compiled with the host C compiler.
The [workflow](../../.github/workflows/native-contracts.yml) runs the matching
Linux binaries on x64 and ARM64 runners. It checks refusal before document
input, malformed frames, deadlines, cancellation and repeated cleanup.
The [quote fixture](../../examples/published-kmp/contracts/fixtures/OfflineQuote.kt)
also runs against the ordinary JVM publication. Neither script publishes to a
remote repository. The regular 2.0 API and artifact inventory stay unchanged.
