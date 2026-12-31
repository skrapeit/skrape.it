# Run the native CLI

Use `skrape` to extract JSON from HTML, keep the evidence and check the same
rule later. The 0.2.0 Developer Preview includes HTTP, domBrowser, sessions
and local MCP. No JVM or installed browser is required.

## Install

On Apple Silicon or glibc Linux x64 with Homebrew, run

```sh
brew install skrape-it/tap/skrape
binary="$(command -v skrape)"
examples="$(brew --prefix skrape)/libexec"
"$binary" --version
"$binary" capabilities --require session
```

For Linux without Homebrew, [verify and extract the archive](distribution.md#linux-archive)
and set both paths in the same shell.

```sh
examples="$PWD/skrape-0.2.0"
binary="$examples/skrape"
```

To compile locally, see the [source build](../../cli/README.md#build-and-try-it).

## Extract a value

```sh
printf '%s' '<aside>Case €9.99</aside><main><b>€499</b></main>' |
  "$binary" extract - --css 'main b' --one
```

Look for `{"value":"€499"}` in `results[0].rows`. With `--one` a
missing or ambiguous price is an error. For several fields use a
[recipe](../2.0/clients.md#native-cli).

## Compare four shops

[Run the four-source recipe](compare.md) to validate a job, inspect field evidence
and repeat the extraction offline. Keep the executable used to save the run.

## Change the source

| Need | Next step |
| --- | --- |
| A public URL | `"$binary" extract --url "$page" --allow-network --css h1` on an approved [HTTP origin](../../cli/http/README.md) |
| The quote after a click | [Run a DOM plan](browser.md) |
| Two pages in one terminal | [Browser sessions](sessions.md) · [Open named pages](../../cli/dom/session.md#two-sessions-in-one-terminal) |
| A page already open in another browser | [Pass a capture](../../cli/handoff/README.md) |
| A scheduled regression check | [Compare a new page with a baseline](../../cli/README.md#validate-and-regression-test-local-fixtures) |

[Command reference](../../cli/README.md) · [Local MCP](local-mcp.md) · [Compatibility and upgrades](distribution.md)
