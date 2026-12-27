# HTTP on desktop Kotlin/Native

[Issue #438](https://github.com/skrapeit/skrape.it/issues/438) ·
[Target rehearsal](0005-desktop-contracts.md) ·
[Independent consumer](../../examples/published-kmp/http)

## Scope

Qualify the existing HTTP API separately from the Kotlin 2.0.0 publication matrix.
The opt-in build stages `it.skrape:skrapeit-fetcher-async:0.0.0-native-contracts`
in `build/native-contracts`. Use that local repository exclusively for `it.skrape`.
The [combined consumer check](https://github.com/skrapeit/skrape.it/issues/440)
will determine release readiness for online domBrowser.

```kotlin
import it.skrape.fetcher.HttpFetcher
import it.skrape.fetcher.Request
import it.skrape.fetcher.SkrapeResponse
import it.skrape.fetcher.response
import it.skrape.fetcher.skrape

suspend fun fetchSource(page: String): String = skrape {
    request { url = page }
    response { body }
}

suspend fun oneHop(page: String): SkrapeResponse =
    HttpFetcher.fetch(Request(url = page, followRedirects = false))
```

Pass `HttpFetcher::fetch` to a browser transport that sets `followRedirects = false`
on **every** request. A 3xx returns the status, headers and body. The browser
owns redirect checks, cookie scope and the remaining deadline. Direct HTTP
calls default to Ktor redirects for GET and HEAD with a 20-send limit.
The desktop defaults permit only HTTP and HTTPS, including redirect targets.
Use one-hop requests with an application policy for untrusted destinations.

A desktop response is limited to 4 MiB of body bytes read from the engine,
before character decoding. This applies to text, binary and supplied clients.
The reader checks one extra byte and rejects an oversize body with
`FetchException` even without a length header. Engine buffers, response headers
and caller-installed plugins are outside this bound. Other targets keep their
existing size behavior.

The default clients install Ktor's request timeout. Use positive whole
milliseconds, with five seconds by default. A request timeout raises
`SkrapeTimeoutException`. Cancelling the coroutine cancels the call. The same
`skrape` block remembers the outcome after failure or cancellation. Only
`scrape()` explicitly sends it again. A disconnect can leave the server-side
outcome unknown.

## Engines and runtime dependencies

The consumer selects engines from Ktor 3.6.2 through
`io.ktor:ktor-client-engine-defaults`. The desktop library names each engine
explicitly to keep it stable if other dependencies add engines.

| Target | Engine, trust and proxy | Observed linkage |
| --- | --- | --- |
| macOS ARM64 | Darwin uses URLSession and system trust and proxy settings. Ktor disables its cookie store. The shared client disables URL caching and credential storage. | `otool -L` shows system libraries including Foundation and Security. No separately installed curl or JVM is required. |
| glibc Linux x64 and ARM64 | Curl uses OpenSSL, the system CA bundle in `/etc/ssl/certs/ca-certificates.crt` and `/etc/ssl/certs`. libcurl can use proxy environment variables. | The Ktor interop KLIB bundles static curl, nghttp2, ssl and crypto archives. `ldd` shows system dependencies including `libz.so.1`, `libcrypt.so.1`, glibc and libgcc. |
| JVM reference | OkHttp uses JVM trust and supports the request proxy DSL. Default and proxy clients treat mutation bodies as single-use, including on an immediate 503 retry hint. | The staged reference runs with a JDK. |

On Debian or Ubuntu, install `ca-certificates`, `zlib1g`, `libcrypt1` and
the usual glibc and GCC runtime packages. Missing CA roots can prevent
HTTPS verification. Missing shared libraries can prevent the executable
from starting, even when the caller intends to work offline. The standalone
parser consumer has no HTTP engine dependency and its Linux binary needs
neither libz nor libcrypt. Keep parser-only distributions separate. Recheck
static library versions, licenses and updates when packaging the HTTP client.

The Linux default creates and closes a Curl engine per fetch, including the
redirect chain. With Ktor 3.6.2 a reused Curl engine intermittently surfaced
an earlier dropped POST as the failure of a subsequent transfer in the
x64 container. The regression fixture alternates failures and successful
reads and counts every POST. This isolation costs connection reuse between
fetches. Darwin retains its shared clients.

The Native default rejects `Request.proxyConfig` before connecting. For custom
trust or proxy settings use `HttpFetcher.withClient(client)`. The caller owns
that client, its retry behavior, timeout plugin and redirect configuration.
For a one-hop transport configure `followRedirects = false` on the **client**.
Avoid retry plugins for mutations. Close a supplied client after the last call.

## Reproduce

On Apple Silicon follow the [toolchain requirements](0005-desktop-contracts.md#reproduce-the-check)
and have Python 3 and OpenSSL 3 available. Run
`bash tools/verification/check-native-contracts.sh`. The script stages and
verifies the desktop artifacts and the JVM reference, checks the KLIB ABI,
runs the JVM and macOS binaries and links the Linux executables.
The [workflow](../../.github/workflows/native-contracts.yml) runs them on
their respective architectures and inspects a minimal Ubuntu 24.04 image.

[The fixture](../../tools/verification/http-fixture.py) uses ephemeral loopback
ports and creates a temporary CA for one injected client. The default must
reject it, then the injected client must verify it and remain usable. This
leaves the host trust store unchanged. A separate listening socket detects
a forbidden redirect even if no HTTP request was sent. The server verifies
exact request counts and observes the connections closing after cancellation
and timeout.
