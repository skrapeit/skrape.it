# Run and maintain the native CLI

Build from a [reviewed source revision](../../cli/README.md#build-and-try-it).
There is no approved public binary yet. The [0.2.0 Developer Preview](../../cli/release/README.md)
targets macOS 26 on Apple Silicon and Ubuntu 24.04 on x86-64. Each archive
contains one executable, examples, the task skill and notices. macOS also
gets a notarized disk image for offline first launch. A development checksum
detects changed bytes. Verify the publisher separately.

## Platform decisions

| Host | Available for testing | Limits |
| --- | --- | --- |
| macOS ARM64 | Offline and combined | Build with Xcode. Test signed and notarized downloads before public distribution. |
| Linux x64, glibc | Offline and combined | Build the offline app on Linux or copy the combined Linux archive from the Apple Silicon build. Check [runtime libraries](../../cli/http/README.md#limits-and-connection-policy). |
| Linux ARM64 | Library tests | No qualified CLI package. |
| Windows, Intel Mac, musl, other targets | Deferred | Parser support alone does not establish executable support. |

The combined build includes HTTP, domBrowser, sessions and local MCP.
The worker needs [executable temporary storage and isolation](../../cli/dom/README.md#layout-and-isolation).
All network access requires a grant. Try the packaged shop without one.

## Verify and run a local build

From `cli/build/packages/cli-v0.2.0-dev` choose the package for the **running**
host. Copy its archive and checksum to an empty directory on that machine.

```sh
name=skrape-cli-v0.2.0-dev-macos-arm64  # or skrape-cli-v0.2.0-dev-linux-x64
shasum -a 256 -c "$name.sha256" &&
  mkdir demo && tar -xzf "$name.tar.gz" -C demo &&
  demo/skrape capabilities --require session
```

Read the included `README.md` for the shop and session examples.
The executable is portable by itself. Retain the notices for redistribution.
On Linux, `sha256sum -c` also works.

## Upgrade and replay

1. Keep the current binary, manifest and saved runs together. Unpack a new
   build into a fresh directory. Confirm `--version` and `capabilities`.
2. Run the same fixtures, then `replay RUN --offline --check`. On
   `INCOMPATIBLE_REPLAY`, use the original binary. Private builds now fingerprint
   the parser and DSL sources. Old runs with `0.0.0-native-contracts` need
   their original executable. Never rewrite a manifest to bypass the check.
3. Switch the command path in the shell or MCP configuration after the
   tests pass. Restore the previous path to roll back. To uninstall, remove
   the registration and extracted directory. Saved inputs remain separate.

## Promote the same build

[Release checks](../../cli/release/README.md) cover versioned assets,
checksums, component inventories and provenance. Direct archives are the
first channel. [npm, pnpm, Homebrew, MCPB and container pilots](../../cli/release/pilots/README.md)
remain private until their installation and rollback tests pass. Use the
[issue tracker](https://github.com/skrapeit/skrape.it/issues/408) for support
with a redacted diagnostic. Never post page contents, credentials or private URLs.
