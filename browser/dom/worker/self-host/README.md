# One native executable, two processes

An opt-in packaging experiment for [#426](https://github.com/skrapeit/skrape.it/issues/426)
and the [native library host](https://github.com/skrapeit/skrape.it/issues/439).
This runs the real DOM worker against a fixed offline shop. There is no live
HTTP, public scraping API or arbitrary input page.

## Build and run

From the repository root on Apple Silicon with the [worker build prerequisites](../../../../CONTRIBUTE.md),
use JDK 25 and Xcode. The bytecode compiler runs on the Mac even for Linux targets.

```sh
./gradlew -p browser/dom/worker -PselfHostPoc=true \
  linkSelfHostReleaseExecutableMacosArm64 \
  linkSelfHostReleaseExecutableLinuxX64 \
  linkSelfHostReleaseExecutableLinuxArm64 nativeNotices

binary=browser/dom/worker/build/bin/macosArm64/selfHostReleaseExecutable/skrape.kexe
"$binary" demo 01067
SELF_HOST_BINARY="$binary" ./gradlew -p tools/automation testSelfHost
```

Copy just the executable for the selected target to the execution host.
Use `linuxX64` or `linuxArm64` in the path for Linux. The checks use Python
as a test harness. The executable itself launches no interpreter or JVM.
Keep the [license](../../../../LICENSE), worker licenses, generated native
notices and parser notices with any copy you distribute.

Example output with process IDs that vary per run

```json
{"host":1234,"worker":1235,"zip":"01067","clicks":2,"requests":2,"totalMinor":50190}
```

- `demo` defaults to 10115. Enter a synthetic five-digit postcode to test state.
  The host checks a stale 128 GB quote, fills the field and clicks the 256 GB
  control. Two clicks in separate batches trigger two in-memory fetch replies.
  A delayed quote retains the input and increments a JavaScript closure counter.
  Reading again adds no request. A final navigation consumes one of two steps
  and ends the session without loading the destination.
- `missing` deliberately waits for a new quote before clicking. Expect exit 1
  with no result. Invalid arguments exit 2. Direct invocation of the private
  role from a terminal exits 71. A failed launch or exchange fails the demo.

## What this proves

The Kotlin host starts its own executable through a small POSIX launcher.
It passes a minimal environment, redirects standard I/O to private pipes
and reuses the [worker entry point](../src/nativeMain/kotlin/Renderer.kt).
The host uses the [existing frame limits](../../protocol/it/skrape/browser/protocol/WorkerWire.kt)
and one five-second deadline for this bounded fixture. It reaps the child on
success and terminates it on failure. No worker extraction or PATH lookup.

On macOS the launcher resolves the executable path and starts it under
`/usr/bin/sandbox-exec` with the [existing profile](../../src/jvmMain/resources/it/skrape/dom/native.sb)
embedded at build time. On Linux the launcher uses `/proc/self/exe` and
the worker installs its [normal seccomp filter](../c/lockdown.c) before
reading the document. Failure to establish isolation must stop the run.
Use native runners for qualification. Emulation can fail even for the
standalone worker.

The channel checks help prevent accidental invocation. They do not authenticate
the parent or prove the complete sandbox policy. The host uses only a fixed
fixture, fixed actions and a simulated GET. This experiment is unsuitable for
untrusted input. Before production, move supervision and framing into the native
library, share the action encoder, test OS policy and executable identity
through upgrades, and qualify signing, limits, cancellation and hostile frames.
A regular Kotlin application needs a separate worker unless it explicitly
implements the child entry point.
