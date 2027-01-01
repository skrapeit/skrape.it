# Run the native CLI

Use `skrape` to extract JSON from HTML, keep the evidence and check the same
rule later. The 0.2.0 Developer Preview includes HTTP, domBrowser, sessions
and local MCP. No JVM or installed browser is required.

## Install

On macOS (Apple Silicon) or Linux (x86-64, glibc), install with Homebrew.

```sh
brew install skrape-it/tap/skrape
```

Homebrew adds the tap automatically. Run `skrape --version` to check the install.

[npm and npx](distribution.md#npm-and-npx) · [Linux without Homebrew](distribution.md#linux-archive) · [Build from source](../../cli/README.md#build-and-try-it)

## Extract a value

The simplest input is a string. The dash reads from the pipe, `--css`
selects a field and `--one` requires one match.

**Offline example.** Read the product price inside `main`. Ignore the accessory.

```sh
printf '%s' '<aside>Case €9.99</aside><main><b>€499</b></main>' |
  skrape extract - --css 'main b' --one
```

Look for `{"value":"€499"}` in `results[0].rows`. A missing or ambiguous
price is an error. For several fields use a [recipe](../2.0/clients.md#native-cli).

## Read a URL

**Live example.** Read the headline on skrape.it. The flag `--allow-network`
grants network access for this command.

```sh
skrape extract --url https://skrape.it/ --allow-network --css h1 --one
```

If the page fills the field after a click, [run a browser plan](browser.md).

## Compare four shops

[Run the four-source recipe](compare.md) to validate a job, inspect field evidence
and repeat the extraction offline. Keep the executable used to save the run.

## Change the source

| Need | Next step |
| --- | --- |
| A public URL | [Choose an HTTP origin and check the response](../../cli/http/README.md) |
| The quote after a click | [Run a DOM plan](browser.md) |
| Two pages in one terminal | [Browser sessions](sessions.md) · [Open named pages](../../cli/dom/session.md#two-sessions-in-one-terminal) |
| A page already open in another browser | [Pass a capture](../../cli/handoff/README.md) |
| A scheduled regression check | [Compare a new page with a baseline](../../cli/README.md#validate-and-regression-test-local-fixtures) |

[Command reference](../../cli/README.md) · [Local MCP](local-mcp.md) · [Compatibility and upgrades](distribution.md)
