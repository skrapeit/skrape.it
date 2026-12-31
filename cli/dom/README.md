# DOM packages and the single executable

This is a development build for [#426](https://github.com/skrapeit/skrape.it/issues/426).
There is no approved public download. On Apple Silicon with the project's
[build prerequisites](../../CONTRIBUTE.md), rehearse the worker and both CLI layouts.

```sh
./gradlew -p tools/automation stageNative
./gradlew -p tools/automation checkNativeDom
./gradlew -p tools/automation checkCliDom
```

The last step builds two offline layouts and a [single executable](SINGLE.md)
with public HTTP, embedded domBrowser, sessions and MCP. The combined
archive is `build/tests/TARGET/dom-cli/skrape-single-TARGET.tar.gz`
for `macosArm64` and `linuxX64` (glibc). Extract it into a fresh directory.
Copy the `skrape` executable to a [supported host](../http/README.md#limits-and-connection-policy).
The example recipes are optional.
The native contracts workflow runs the archives on the matching hosts.
For a longer offline check, run `python3 -B cli/dom/qualify.py /path/to/verified/skrape`
from this checkout with Python 3 and `pgrep` available. This opens 1,000
pages in 125 owners. It checks stale calls, interrupts, worker cleanup,
the eight-open budget and a 256 MiB child peak RSS threshold. It also
expires a session and kills a test worker. Run it on a dedicated host so
another worker cannot interfere with the temporary directory check.
Local builds run a 16-cycle subset. CI also checks the host against the
manifest before running 1,000 cycles. The report includes the binary
digest and host. It cannot certify a different host or build.
For a trusted local build, from that directory on macOS, try

```sh
mkdir sample
tar -xzf skrape-companion-macosArm64.tar.gz -C sample
sample/skrape capabilities
printf '%s' '<main id="p">old</main><script>document.getElementById("p").textContent="19.95"</script>' |
  sample/skrape extract --engine dom --css '#p' --save run --save-inputs
sample/skrape replay run --offline
```

Local extraction is inert unless you pass `--engine dom` on `extract`.
The offline engine accepts files and stdin, loads no external resources,
does not follow a navigation and has no access to the HTTP provider.
The base URL is supplied to the session. Same-origin history changes update
the extraction and replay base. Synthetic inline origins stay private.
Query, fragment and path parameters are allowed on a live, unsaved base.
A history change to such a base fails the source when saving to keep the
address out of the archive. A script error, quota failure,
navigation or oversized output fails the source. Never fall back to stale
HTML. Both input and snapshot have a 1 MiB budget. Evidence and optional
snapshot storage describe the **final rendered HTML**. The manifest records
the worker digest as its renderer version. Replay verifies the final bytes
without probing, starting or repeating a worker.

## Build against a pinned library

The local parser and DSL are available from the standard Kotlin build.
The combined executable also needs desktop variants of `fetcher-base`,
`fetcher-async`, `browser` and `browser-dom`. Those variants are built from
source and linked into the CLI. They are outside the 2.0.0 Central matrix.

1. In a clean checkout of the reviewed library commit, run
   `./gradlew -p tools/automation stageNative` on Apple Silicon.
   Keep the verified `build/native-contracts` repository private. It includes
   the matching worker, launcher interop and metadata. Its `support/` folder holds
   the matching policy sources and parser attribution.
2. In a separate CLI checkout, copy that repository to an empty
   `build/native-contracts` directory. Keep the matching Gradle catalog,
   native Ktor version, Gradle wrapper, `tools/automation`, `skills/skrape-cli` and `LICENSE`. Use a fresh
   directory per revision. The local version string alone cannot identify
   a build. Record the library and CLI commit IDs and archive digests together.
3. Run `./gradlew -p tools/automation buildStagedCli`. No library source checkout is required.
   The full repository adds the network fixture and provider tests above.
   The [CLI settings](../settings.gradle.kts) resolve all `it.skrape` modules
   exclusively from that repository. Test the Linux artifacts on Linux too.

CLI changes that use these contracts can ship independently. A new provider
API or platform needs fresh qualification. Making the desktop variants
available to external Kotlin consumers would require a library release.

## Run a plan on one offline document

The [Shop B fixture](shop-b.html) starts with 39900 cents for the wrong
variant. In one worker, enter the region, confirm with Enter and click the
black 256 GB variant. The page schedules its update on a timer. Wait for
the readiness marker and check both the SKU and the delivery region before
projecting the final price. From the repository root, set `binary` to a
packaged DOM executable and try either form.

```sh
"$binary" extract cli/dom/shop-b.html --engine dom --css '#offer' --attr data-eur-cents --type uint \
  --step 'fill:#region=region' --param region=DE --step enter --step 'click:#black' \
  --step 'wait:#offer[data-ready=yes]' --step 'assert:#offer[data-sku=BLACK-256-X1][data-region=DE]'
"$binary" extract cli/dom/shop-b.html --engine dom --css '#offer' --attr data-eur-cents --type uint \
  --plan cli/dom/shop-b.json --param region=DE --save shop-b --save-inputs
"$binary" replay shop-b --offline
```

Both plans yield 48900. The fixture models the phone price in the
four-shop example. Delivery cost and comparison remain host decisions.
The [v1 plan](shop-b.json) and repeated flags share one compiler. A final
extraction is implicit. Use only public parameter values. They are visible
to the host process and page, and can appear in the rendered snapshot.
Use `--plan` or `--step` exclusively. Supply each named parameter once.

Up to 32 ordered steps run on one document. Click and fill accept simple
ASCII ID selectors, checked for exactly one match in the serialized light
DOM. Enter immediately follows fill. It requires the very same connected, focused
control in the original document and form when Enter runs. A new private
ticket binds each host fill to this check. A page calling `fillControl`
cannot transfer the ticket to another input. An older worker without the
guarded operation fails closed. Ordinary Kotlin `press(Key.Enter)` keeps
its focused-element semantics. Wait and assert accept an ID or
lowercase tag with up to four exact unquoted data-attribute conditions.
Use explicit markers for the postcondition. Wait uses the worker's bounded
timer queue. Assert makes no changes. Shadow trees and frames are outside
this preview. No flag accepts JavaScript. Keep untrusted instructions on
the page separate from your approved actions.

Failures identify the one-based step and reason, with the observed count
for rejected targets. After one or more successful steps, the last confirmed
observation includes the step number and snapshot digest. A failed action
never returns rows or retries a click. A saved failure preserves the plan
and confirmed checkpoints without a final page. Navigation is denied.
A successful save records the normalized
plan without parameter bindings and a receipt of ordered step types,
counts and snapshot digests. Replay checks these files, the plan binding
and final HTML digest, then evaluates only the final capture. It does
not reconstruct intermediate HTML. Local digests cannot authenticate a
wholesale replacement of the archive.

## Try an explicitly granted online plan

The single executable uses the [Native HTTP destination grant](../http/README.md).
Only the separate test binary maps a reserved name to loopback. The archive
excludes that resolver. From the repository root on Apple Silicon try

```sh
mkdir -p single
tar -xzf build/tests/macosArm64/dom-cli/skrape-single-macosArm64.tar.gz -C single
binary=single/skrape
"$binary" capabilities
"$binary" extract --engine dom --url "$approved_offer" --allow-network \
  --plan cli/dom/shop-b.json --param region=DE \
  --css '#offer' --attr data-eur-cents --type uint --save selected --save-inputs
"$binary" replay selected --offline
```

Check `dom.network` first. Use the sample plan only on an equivalent page.
Grant a trusted public, read-only origin. The grant permits same-origin
GETs initiated by page scripts and actions, including requests you did
not name individually. Never submit private data. The host resolves once,
checks robots rules and holds cookies in memory. Each navigation starts
a new isolated worker with only the outstanding actions. The grant covers
five requests including robots, a 20-second overall deadline and at most
1 MiB per response. This prototype accepts 200 responses with UTF-8
or unspecified encoding. It denies HTTP redirects. See the HTTP preview
for limits on naming, networking and URL redaction. Its GET policy does
not provide the full platform security model of a general web browser.

A successful result records the effective public URL, request count,
time and digest of the final serialized HTML. A failure can report
`DOM` when a rendered result is unavailable. The CLI never repeats
an uncertain click. Saving the final HTML may retain page content,
including visible form data. Use a private directory and public fixtures.

Online success cases use a release-optimized test build with a loopback
resolver. Public-network qualification of the final download remains open.
The [online test](online.py) verifies the same Shop B price and digest
for flags and a stored plan. Each run reads robots once, loads one page
and requests one quote with a path-scoped cookie. A second page checks
that a navigation consumes the first click before the next one runs.
The suite also covers blocked destinations, redirects, request exhaustion,
cancellation and replay after server shutdown.

## Layout and isolation

- The companion binary resolves its own real location through the OS and
  looks for exactly `skrape-worker` next to it. Keep the two files together.
  A symlink to the worker or a stale digest is rejected. Renaming or linking
  the host works. No executable lookup uses the working directory or PATH.
- The embedded binary includes the same worker image in the executable.
  Both layouts compile in a SHA-256 from the staged JVM artifact and pass
  the image to the published [Native host](../../docs/decisions/0007-native-dom-worker.md).
  The release archives include the policy sources and notices. No browser,
  JVM or runtime download is required.
- The library creates a private executable copy in /private/tmp on macOS or
  /tmp on Linux, exchanges the protocol over a private socket, removes the
  copy at readiness and supervises the child. Both layouts need writable,
  executable scratch space and the OS policy from the Native host. A nested
  macOS sandbox can prevent the required worker isolation. Linux requires
  the supported glibc, CPU limit and seccomp configuration.
- `capabilities` and explicit DOM extraction test an inert page first.
  Check `dom.reason` for `READY`, `NOT_PACKAGED`, `WORKER_MISSING`,
  `WORKER_MISMATCH` or `ISOLATION_UNAVAILABLE`. Any failure reports
  `browser: false`. There is no unsandboxed retry. Plain HTML still works.

## What is verified

Each invocation generates one disposable signing key. The harness checks
detached signatures and SHA-256 over the archives before unpacking, rejects
a modified message and checks the macOS linker's ad hoc signatures.
The bundled rehearsal public key demonstrates consistency only. A trusted
publisher signature, Apple notarization and an installed upgrade and rollback
test remain release gates. Never distribute a rehearsal artifact as an
official release. Remove the unpacked directory to uninstall it and delete
any saved runs separately.

The CLI probes both layouts with a stale price, script limits, navigation,
cancellation, denied isolation, renamed paths and offline replay. The
library tests cover the same protocol and typed actions on JVM and Native,
including malformed frames and cancellation. The harness logs compressed
bytes, first extraction time including a probe, and peak RSS of the first extraction
measured separately for each layout. The published Native fixture reports
the mean click plus snapshot time in a preloaded page over 20 iterations.
Compare runs only on the same host and toolchain.

Keep both candidates experimental. The embedded variant still stages a
private worker file. [The self-host experiment](https://github.com/skrapeit/skrape.it/pull/441)
re-enters a single executable in another role. That mode has not qualified
as a production Native library launcher. No CLI flag dispatches that role.
No library release or Maven publication depends on this packaging step.
