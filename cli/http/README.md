# Extract one public page

The HTTP preview adds an explicit URL input to [extract](../README.md).
Use an inert file or stdin whenever a saved page answers the question. Use
only public URLs you have permission to access. The caller grants the initial
origin for this invocation. A recipe, job or page cannot grant network access.

```sh
skrape-public capabilities --json
skrape-public extract --url https://shop.example/offer --allow-network --css '#price'
skrape-public extract --url https://shop.example/offer --allow-network --recipe offer.json --jsonl
```

Replace the example origin with an authorized shop. Use a URL without credentials
or secrets. Command arguments may appear in process lists and shell history.
Omitting the grant, supplying a blocked destination, mixing a URL with stdin,
a file or a base override, or passing an invalid rule fails before fetching.
Same-origin relative redirects resolve against the current URL. The final
page supplies the base for field conversion. The shortcut and saved rule use
the same parser as the [local command](../README.md#run-the-local-cli).

## Read the result

JSON and JSON Lines include a [capture](../contracts/v1/result.schema.json)
on the source record. Here is a successful fetch with a redirect.

```json
{
  "requestedUrl": "https://shop.example/start",
  "finalUrl": "https://shop.example/offer",
  "requests": 3,
  "status": 200,
  "capturedAt": "2026-01-01T10:00:00Z",
  "encoding": "UTF-8",
  "sha256": "86b8314803dc9e4d3fb3c4eaf7b06bf3068a85e0060db8c45f7c7604c81caa0b"
}
```

The digest identifies the decoded HTML encoded as UTF-8, before parsing.
The timestamp marks completion. URL metadata omits queries and fragments.
User info and semicolon path parameters are rejected. Only supply public paths.
An explicitly selected field may itself contain sensitive data. Headers, cookies
and raw response bodies are never added to diagnostics.

Failed acquisition returns exit 4, partial coverage and no rows. Inspect
`capture.reason` for policy, status, timeout, transport or size failures.
A denied redirect retains the redirect status. The denied URL is never loaded.
The exact encoded query, including repeated flags and interleaved keys, is
shared between the robots check and the library request. A fragment-only
redirect stops before another request. A DNS failure returns `TRANSPORT`
with zero requests. A private DNS answer is an authorization failure.
If no response headers were available, status is null. A successful fetch can
still have unresolved fields and exit 3. No retries, browser fallback, cookies
between requests or stored page bytes are implied. Local extraction is inert
even in this build. [Offline replay](../README.md#save-and-verify-a-run) checks the saved decoded HTML and performs no HTTP requests.

## Limits and connection policy

- HTTP and HTTPS GET only. The preview accepts ASCII DNS names on standard
  ports with public IPv4 answers. It rejects numeric hosts, local names,
  private, loopback and special-use answers, mixed public/private A records,
  IPv6 literals and encoded or dot-segment paths. Only same-origin redirects
  are eligible. No login, custom credentials, environment proxies or uploads.
- A conservative [robots.txt](https://www.rfc-editor.org/rfc/rfc9309.html)
  check runs first. 404 and 410 mean no rules. Other failures and redirects
  on this file deny access. Matching SkrapeIt and wildcard groups both apply.
  Disallow takes precedence, a wildcard denies its prefix and unsupported
  rate or delay requirements stop the run. These rules can decline a page
  that a full robots implementation could accept. They grant no legal rights.
- Five total requests including robots and redirects, eight seconds per
  request and a 20-second acquisition deadline. A blocking system DNS lookup
  can delay cancellation. SIGINT terminates the single command and closes
  sockets. Treat incomplete output as interrupted.
- A complete 200 response is required. Partial responses, a range, premature
  EOF, error statuses and unsupported media types fail. The library enforces
  4 MiB per body. The command accepts up to 1,048,576 UTF-8 bytes after decoding
  HTML, XHTML or plain text using UTF-8 or ISO-8859-1. UTF-8 is the default.

The CLI supplies a Ktor Curl client to the existing
[HttpFetcher.withClient](../../docs/decisions/0006-desktop-http.md) one-hop
path on both hosts. The macOS default library client uses Darwin. This build
chooses Curl explicitly to keep the same proxy and DNS policy on both systems.
A short-lived loopback listener accepts only the granted name and port through
the [SOCKS5 interface](https://curl.se/libcurl/c/CURLOPT_PROXY.html). It
connects only to the pinned numeric address from the checked A records.
The listener forwards bytes without interpreting HTTP or terminating TLS.
This avoids a second hostname lookup between authorization and connection.
A loopback socket must be available. Run in a trusted process environment and
use separate egress controls on shared machines.

TLS verification stays on and uses the original hostname. The CA file is
`/etc/ssl/cert.pem` on macOS ARM64 and `/etc/ssl/certs/ca-certificates.crt`
on glibc Linux x64. Linux also needs the system zlib, libcrypt and compiler
runtimes. Curl and its TLS dependencies come from Ktor 3.6.3. Recheck licenses
and static dependency versions before distributing this development build.
The normal offline executable links no HTTP client, network policy or worker.

## Build and verify

Use the [Native rehearsal](../../docs/decisions/0008-native-online.md) on
Apple Silicon. Provide the repository and version explicitly. This example
uses the local rehearsal coordinates and publishes nothing externally.

```sh
bash tools/verification/check-native-contracts.sh
bash tools/verification/check-cli-http.sh 0.0.0-native-contracts
./gradlew -p cli -PcliHttp=public -PskrapeitVersion=0.0.0-native-contracts \
  "-PskrapeitRepository=$PWD/build/native-contracts" :app:linkReleaseExecutableMacosArm64
cli/app/build/bin/macosArm64/releaseExecutable/skrape-public.kexe capabilities
```

Use `:app:linkReleaseExecutableLinuxX64` for Linux. The CI fixture build
has a different name, never resolves DNS and grants only the synthetic
`offer.invalid` name on a loopback test port. Its temporary CA is accepted
only in this test build. Do not ship it. The [subprocess suite](check.py)
uses the same [quote](../../examples/published-kmp/online/quote.html) as
the published Kotlin HTTP and DOM consumers. It compares field values, counts
requests and checks that redirects cannot reach a separate listening socket.
