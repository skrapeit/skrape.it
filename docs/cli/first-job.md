# Run the native CLI

Use `skrape` to extract JSON from HTML, keep the evidence and check the same
rule later. The source preview runs on Apple Silicon and glibc Linux x64.
The executable needs no JVM or installed browser.

## Build from source

Use JDK 25 and the [build prerequisites](../../CONTRIBUTE.md).
From the repository root on Apple Silicon with Xcode, build the CLI with HTTP,
domBrowser, sessions and MCP.

```sh
./gradlew -p tools/automation buildCli
binary="$PWD/cli/build/linked/macosArm64/skrape-embedded-public.kexe"
"$binary" capabilities --require session
```

The build also creates the Linux x64 archive.
For a smaller static build on either platform, see the
[build commands](../../cli/README.md#build-and-try-it).
[Verify and unpack an archive](distribution.md#verify-and-run-a-local-build)
before using it outside the checkout.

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
