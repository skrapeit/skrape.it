# Offline DOM package rehearsal

This is a development build for [#426](https://github.com/skrapeit/skrape.it/issues/426).
There is no approved public download. On Apple Silicon with the project's
[build prerequisites](../../CONTRIBUTE.md), rehearse the worker and both CLI layouts.

```sh
bash tools/verification/check-native-contracts.sh
bash tools/verification/check-native-dom.sh
bash tools/verification/check-cli-dom.sh 0.0.0-native-contracts
```

The last step builds a companion and an embedded candidate for each of
macOS ARM64 and glibc Linux x64. Inspect `build/tests/TARGET/dom-cli`.
The native contracts workflow runs the archives on the matching hosts.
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
HTML. Both input and snapshot have a 64 KiB budget. Evidence and optional
snapshot storage describe the **final rendered HTML**. The manifest records
the worker digest as its renderer version. Replay verifies the final bytes
without probing, starting or repeating a worker.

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
