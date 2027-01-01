# Run and maintain the native CLI

The [0.2.0 Developer Preview](https://github.com/skrapeit/skrape.it/releases/tag/cli-v0.2.0)
includes the CLI and the local MCP server. Each package includes the
executable, examples, extraction skill, component inventory and notices.

| Qualified host | Install |
| --- | --- |
| macOS 26 on Apple Silicon | [Homebrew](#homebrew) |
| Ubuntu 24.04 on x86-64 glibc | [Linux archive](#linux-archive) or [Homebrew](#homebrew) |

Windows, Intel Mac, Linux ARM64 and musl have no qualified CLI download.
The DOM worker needs isolation and executable temporary storage. If
`capabilities` reports unavailable isolation, use static extraction.

## Homebrew

```sh
brew install skrape-it/tap/skrape
skrape --version
```

The [tap](https://github.com/skrape-it/homebrew-tap) pins the SHA-256 of
each prebuilt package. On macOS this preview has an ad hoc signature and
no Apple notarization. Keep Gatekeeper enabled. A standalone macOS installer
is outside this preview.

The [DOM plan](browser.md), [sessions](sessions.md) and [four-shop comparison](compare.md)
use sample files from `$(brew --prefix skrape)/libexec`. You can run
`skrape` from any directory.

## npm and npx

The [npm preview](https://www.npmjs.com/package/@skrapeit/cli) runs the same native
executable as Homebrew. It needs Node.js 22.14 or newer and the optional package
matching your platform. Check for the released version before installation.
A `0.0.0-stage` placeholder contains no CLI.

```sh
npm view @skrapeit/cli@0.2.0 version
npx @skrapeit/cli@0.2.0 --version
```

For a persistent `skrape` command use `npm install --global @skrapeit/cli@0.2.0`.
In a project, use `pnpm add -D -E @skrapeit/cli@0.2.0` and `pnpm exec skrape --help`.
Keep your lockfile. For an existing pnpm dependency use
`pnpm update --save-exact @skrapeit/cli@0.2.0` with the desired version.
Remove a global installation with `npm uninstall --global @skrapeit/cli`.

The launcher checks the platform and executable digest. Keep optional
dependencies enabled. Copy sample jobs into your workspace because the
CLI rejects hard-linked job files in shared package stores.
For agents, [connect the installed CLI over stdio](local-mcp.md).

## Linux archive

In an empty directory on x86-64 glibc Linux, download and verify both files.
Use the [GitHub CLI](https://cli.github.com/) for the publisher check.
You can verify on a separate machine before copying the archive.

```sh
set -e
base=https://github.com/skrapeit/skrape.it/releases/download/cli-v0.2.0
name=skrape-cli-v0.2.0-linux-x64
curl -fLO "$base/$name.tar.gz"
curl -fLO "$base/$name.sha256"
sha256sum -c "$name.sha256"
source_sha="$(gh api repos/skrapeit/skrape.it/commits/cli-v0.2.0 --jq .sha)"
gh attestation verify "$name.tar.gz" --repo skrapeit/skrape.it \
  --source-digest "$source_sha" --source-ref refs/heads/master \
  --signer-workflow skrapeit/skrape.it/.github/workflows/native-contracts.yml
mkdir skrape-0.2.0
tar -xzf "$name.tar.gz" -C skrape-0.2.0
export PATH="$PWD/skrape-0.2.0:$PATH"
skrape --version
```

The `export` makes `skrape` available in this terminal. To use it in future
shells, put the verified executable in a directory on your `PATH`. Keep the
extracted folder for the sample files.

A checksum detects changed bytes. The attestation identifies the build
workflow and source commit. Stop if either check fails.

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

Keep a copy of the current executable with your saved runs **outside**
the installation directory. Run `brew upgrade skrape-it/tap/skrape` or
unpack a new archive in a fresh directory. Check `skrape --version` and
`skrape replay RUN --offline --check` before changing the MCP path.
If the new binary reports `INCOMPATIBLE_REPLAY`, select the saved executable
to replay that run. Never edit its manifest to bypass the version check.

To remove the CLI, unregister it from your MCP host and run
`brew uninstall skrape-it/tap/skrape` or remove the extracted directory.
Saved runs outside that directory remain available.

For support, share a redacted diagnostic in the [issue tracker](https://github.com/skrapeit/skrape.it/issues/408).
Keep page contents, credentials and private URLs out of reports.
