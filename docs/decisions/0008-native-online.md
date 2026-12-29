# Qualify desktop HTTP and online domBrowser together

[Issue #440](https://github.com/skrapeit/skrape.it/issues/440) ·
[Standalone application](../../examples/published-kmp/online) ·
[Qualification workflow](../../.github/workflows/native-contracts.yml)

## Release decision

Keep 2.0.0 on its existing 97 publications. Qualify the desktop additions for a
separate, explicitly versioned library release. Rehearse all 109 publications
with `0.0.0-native-contracts` and Maven Central publishing disabled. The twelve
extra variants are macOS ARM64, Linux x64 and Linux ARM64 for fetcher base,
fetcher async, browser and browser DOM. The parser and DSL already have these
targets. The online factory is available only in the desktop variants.

The rehearsal version is local and unsigned. Do not distribute it. To cut a
release, select a reviewed commit and a new version, review the target and
dependency pins, and run the complete release and Native consumer checks
against the candidate before signing. Keep the candidate private if a required
host cannot run its tests. The preview switch rejects release coordinates.
This change does not select a public version or publish any artifacts.

## Opt in locally

Use [the desktop toolchain](0005-desktop-contracts.md#reproduce-the-check)
on Apple Silicon with Python 3 and OpenSSL 3. Run these commands from the root.

```sh
bash tools/verification/check-native-contracts.sh
bash tools/verification/check-native-dom.sh
bash tools/verification/check-native-online.sh 0.0.0-native-contracts
```

Resolve `it.skrape` exclusively from `build/native-contracts` through Gradle
[settings](../../examples/published-kmp/online/settings.gradle.kts).
Use the same explicit version for each dependency.

```kotlin
commonMain.dependencies {
    implementation("it.skrape:skrapeit-browser-dom:0.0.0-native-contracts")
    implementation("it.skrape:skrapeit-fetcher-async:0.0.0-native-contracts")
}
```

Read the matching worker image as bytes. Pin its SHA-256 digest independently
in your trusted package. Ship its licenses and notices as described in
[offline packaging](0007-native-dom-worker.md#packaging-and-isolation).
The tested distribution uses the companion from the same local JVM artifact
that contains the checked worker manifest. The Native application needs neither
a running JVM nor an installed browser. A combined CLI executable remains optional.

In your desktop source set, supply the worker and the library transport.

```kotlin
import it.skrape.browser.BrowserRequest
import it.skrape.browser.dom.DomWorker
import it.skrape.browser.dom.domBrowser
import it.skrape.core.htmlDocument
import it.skrape.fetcher.HttpFetcher

suspend fun price(image: ByteArray, expectedSha256: String): String {
    val browser = domBrowser(
        worker = DomWorker(image, expectedSha256),
        fetch = HttpFetcher::fetch,
        allowUrl = { it.startsWith("https://shop.example/") },
    )
    val page = browser.render(BrowserRequest("https://shop.example/cart").apply {
        actions {
            click("#choose")
            waitFor("#price")
        }
    })
    return htmlDocument(page.html).findSingle("#price").text
}
```

## Inspect between actions

The desktop preview also supports a [staged consumer](../../examples/published-kmp/contracts/src/nativeMain/kotlin/it/skrape/consumer/Online.kt)
that reads an offer before deciding whether to click. Supply a verified
`DomWorker`, a single-hop transport and a grant for this exact origin.

```kotlin
import it.skrape.browser.dom.DomOnlineSession
import it.skrape.browser.dom.DomWorker
import it.skrape.fetcher.HttpFetcher

suspend fun select(worker: DomWorker): String {
    val origin = "https://shop.example"
    return DomOnlineSession(worker, "$origin/", HttpFetcher::fetch, { it.startsWith("$origin/") }).use { page ->
        val before = page.snapshot()
        check(before.scriptErrors.isEmpty())
        val after = page.snapshot { click("#select") }
        check(after.scriptErrors.isEmpty())
        after.html
    }
}
```

The first snapshot loads the document. Subsequent actions use the retained
worker until navigation. Only same-origin destinations can be approved.
The host checks redirects and scopes cookies to this session. A new document
gets a new worker. Only unconsumed steps continue. The session allows 64
frames, 64 actions and eight documents with a total deadline of 20 seconds
by default. Each exchange, including its resource loads, has at most five
seconds. After an expired deadline the next operation fails and closes the
session. Always close on idle or cancellation. Cancel the calling coroutine
to interrupt an in-flight HTTP operation. Never retry a failed click.

This API uses the default same-origin resource policy. Keep it separate
from browser-policy rendering with CSP or cross-origin permissions. No
2.0.0 artifact or regular ABI baseline changes.

## Boundaries and checks

The host performs all I/O. The isolated worker has no network access. The
backend uses one-hop requests with a single overall deadline. It checks each
destination, scopes cookies to the render, and continues only the remaining
actions after navigation. The required URL predicate supplements the network
policy of the host. A URL alone cannot establish which address will be reached.
Use only trusted destinations and restrict egress separately. A supplied
transport must honor the remaining timeout, disable automatic redirects and
avoid replaying uncertain actions. A second read in the same `skrape` block
reuses a failed or cancelled render. Start a new render only after deciding
whether the previous action may already have taken effect.

Resources default to the same origin. Browser mode adds CSP and subresource
integrity checks. SHA-256 and SHA-512 use Okio 3.18.2 on Native. SHA-384
requirements cannot match there. A strongest SHA-384 integrity requirement
rejects the resource even when a weaker hash matches. The JVM supports all
three algorithms. Enable `ResourcePolicy.BROWSER_WITH_REQUESTS` only for
trusted pages that need writes. See [HTTP and TLS](0006-desktop-http.md) for
limits, trust stores, proxy behavior and runtime dependencies.

| Host exercised by the workflow | Transport | Worker |
| --- | --- | --- |
| JVM reference on Apple Silicon | Ktor 3.6.3 OkHttp | bundled macOS ARM64 |
| macOS ARM64 on `macos-26` | Ktor 3.6.3 Darwin | sandbox-exec |
| glibc Linux x64 on `ubuntu-latest` | Ktor 3.6.3 Curl | glibc 2.34+ and seccomp TSYNC |
| glibc Linux ARM64 on `ubuntu-24.04-arm` | Ktor 3.6.3 Curl | glibc 2.34+ and seccomp TSYNC |

Kotlin 2.5.0 links the applications on Apple Silicon. Each Linux runner runs
the matching executable on its own architecture without a checkout. The
publication verifier checks the POMs, metadata, variant SHA-256 checksums,
documentation, worker checksums and licenses. The preview ABI check accepts
only the [reviewed desktop additions](../../tools/verification/dom-desktop.klib.api).
Regular CI continues checking the release ABI, existing targets and published
consumer imports.

The [external test](../../tools/verification/check-native-online.sh) copies the
Maven repository, standalone consumer and the shared CLI recipe engine to a
temporary directory. The application compares both the Kotlin selector result
and the CLI recipe field on [static HTML](../../examples/published-kmp/online/quote.html)
and the scripted quote. The loopback server checks exact request counts, cookie
scope, redirects and a cancelled POST. The application checks worker cleanup
after success, refusal, deadline, cancellation and a dropped response.
This exercises the provider boundary for [CLI HTTP](https://github.com/skrapeit/skrape.it/issues/416)
and [CLI DOM](https://github.com/skrapeit/skrape.it/issues/426). The commands
own grants and presentation. Both can call the same library APIs.
