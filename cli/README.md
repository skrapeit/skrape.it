# Native CLI reference

[First job](../docs/cli/first-job.md) · [Local MCP](../docs/cli/local-mcp.md) · [Browser sessions](dom/session.md) · [Distribution](../docs/cli/distribution.md)

## Install 0.2.0 Developer Preview

```sh
brew install skrape-it/tap/skrape
skrape capabilities --require session
```

See [supported hosts, the Linux archive and upgrade instructions](../docs/cli/distribution.md).

## Build and try it

Use the [repository prerequisites](../CONTRIBUTE.md) and run from its root.
The complete build requires Apple Silicon and Xcode. It produces macOS
ARM64 and Linux x64 executables with HTTP, domBrowser, sessions and MCP.

```sh
./gradlew -p tools/automation buildCli
binary="$PWD/cli/build/linked/macosArm64/skrape-embedded-public.kexe"
"$binary" capabilities --require session
```

The [archives](../docs/cli/distribution.md) contain examples and component
inventories. See [0.2.0 qualification](release/README.md) for the download tests.
To rebuild with an existing [private library repository](dom/README.md#build-against-a-pinned-library),
use `./gradlew -p tools/automation buildStagedCli`. Rerun the full build after library changes.

For static extraction and offline MCP, choose the host and build only the local CLI.

```sh
# On Apple Silicon
./gradlew -p cli :app:linkReleaseExecutableMacosArm64
binary="$PWD/cli/app/build/bin/macosArm64/releaseExecutable/skrape.kexe"

# On glibc Linux x64
./gradlew -p cli :app:linkReleaseExecutableLinuxX64
binary="$PWD/cli/app/build/bin/linuxX64/releaseExecutable/skrape.kexe"
```

`capabilities --require html|http|dom|session` checks one feature. An
unavailable feature exits 2 with a diagnostic on stderr. HTTP availability
describes the build. The probe makes no web request and grants no access.

## Run the local CLI

```sh
"$binary" --help
"$binary" --version
"$binary" capabilities --json
printf '<h1>Offer</h1>' | "$binary" extract - --css h1 --one
"$binary" extract cli/smoke/offer.html --css 'main .now' --attr data-eur-cents --type uint --key price
"$binary" extract --recipe cli/contracts/v1/examples/offer.json --table < cli/contracts/v1/examples/a.html
"$binary" run cli/contracts/v1/examples/job.json --jsonl
```

The one-field shortcut requires exactly one match. It compiles the selector
as the row rule in a [v1 recipe](contracts/v1/recipe.schema.json), then
reads the row's own text or attribute into `value` by default. The price
example yields `{"price":49900}` and ignores the accessory. To reproduce it
with `--recipe`, save the following as a UTF-8 file.

```json
{
  "recipeVersion": 1,
  "selector": "main .now",
  "expectRows": 1,
  "fields": [
    {"key": "price", "css": "", "attr": "data-eur-cents", "type": "uint", "expect": "one"}
  ]
}
```

Use `--source ID` to replace the default ID `input` for one document. Pass
`--base-url https://shop.example/path/` to either command for relative
`url` conversions. It applies to all inputs of the command. No URL is fetched.

The [example job](contracts/v1/examples/job.json) names a recipe and a file
per source. Each name must be a [simple ID](contracts/README.md#reading-the-contracts)
in the job's directory. Only use directories you approve for reading. The
process holds that directory open and refuses symbolic links and special files.
It validates all recipes before reading a page. An invalid rule rejects the
entire job. An unreadable page fails just its source. Input limits are
1,048,576 bytes per page, 131,072 per job or recipe and 64 sources per run.
Use `capabilities` to inspect versions, operations and other budgets. A
checkout and its private Native build report the same source digest as
`parserVersion`. A versioned Maven build reports the resolved version.
Keep old binaries for runs saved with the previous `checkout` identifier.

Choose `--format json` (default), `--format jsonl` or `--format table`.
The flags `--json`, `--jsonl` and `--table` are equivalent shortcuts.
The [wire format](contracts/README.md#source-records-evidence-and-output)
keeps source order and ends with a summary. Run diagnostics also appear on
stderr as JSON Lines. The example job exits 3 with A resolved and D and M
requiring review. A complete success exits 0. Preflight exits 2 with a
single diagnostic on stderr and empty stdout. All sources failing or a
broken output pipe gives exit 4. Always check the summary and process exit.

The offline build reports `CAPABILITY_UNAVAILABLE` for bound inputs, URL
acquisition and browser actions. Select only the fields you need.

The [four-shop example](examples/four-shops/README.md) shows how a host can
compare delivered prices, handle ambiguous offers and replay a decision.

## Save and verify a run

```sh
"$binary" run cli/contracts/v1/examples/job.json --save offers --save-inputs
"$binary" replay offers --check
"$binary" replay offers --offline
"$binary" explain offers --source D
```

The example intentionally exits 3 on run and replay. Shop D has two prices.
`explain` identifies both nodes as `D/1/price/1` and `D/1/price/2`. The
locator is a row, field and candidate ordinal under the exact saved recipe.
Look up the selector at the zero-based rule pointer. A missing match has a
diagnostic instead. All evidence raw values are redacted. Rows still contain
the selected values. Use `--continuation TOKEN` with the same saved run and
source to read the next 16 references. Tokens expire with the saved files.
An unsaved run or replacement rule returns `continuationUnavailable` with
`RUN_NOT_SAVED` when truncated. To page through those matches, save an
extraction with the desired rule on the same input.

`--save DIR` writes a new private directory with the original job, numbered
rules, canonical JSON Lines results and a [manifest](contracts/v1/saved-run.schema.json)
written last. An extract shortcut generates a single-source job referencing
`input.html`. This alone saves **no HTML**. Approve an original directory
again with `replay DIR --inputs ORIGINALS`. Files must be regular files
with matching bytes. For stdin or an HTTP response, provide the exact decoded
document as `ORIGINALS/input.html` or opt into `--save-inputs` during capture.
A missing acquisition has no digest and cannot be replayed.

Use only a trusted parent directory and public, credential-free bases and
rules. Bases containing a query, fragment or path parameters cannot be saved.
URLs from the HTTP provider omit queries and fragments. Job filenames, rules,
selected fields and opt-in snapshots can contain personal data. Do not select
tokens or save private pages. Permissions are at most 0700 and 0600. The v1
limits allow up to 64 pages of 1 MiB, 64 recipes of 128 KiB, 128 KiB each
for job and manifest, and 8 MiB of results per directory. There is no global
cache or automatic cleanup. Delete the directory, including incomplete saves,
when it is no longer needed. Keep trusted copies. Digests detect changes but
cannot authenticate a replacement archive.

Keep the original executable for archives saved with the previous 64 KiB
page budget. Replay rejects a different budget with `INCOMPATIBLE_REPLAY`
at `/limits` when all version identifiers still match.

Replay is always offline and checks every component before emitting any row.
`--check` returns availability or a preflight error naming the first missing,
changed, redacted or incompatible component. Use the same CLI and parser build.
Exact replay reproduces the original run ID, results and exit status. To
test the effect of a different rule on the very same pages, run

```sh
"$binary" replay offers --recipe cli/contracts/v1/examples/first-price.json
```

This control selects the first price on D and produces 46900. The saved
baseline still reports both candidates. That difference comes from the
selector and gives no evidence that the actual price changed. The new
evaluation gets a fresh ID. No command rewrites the baseline.

## Validate and regression-test local fixtures

From the repository root, exercise a shop and event listing with the
[fixture job](contracts/regression/job.json). Work in a fresh directory
for the two baselines.

```sh
fixtures=$(mktemp -d)
cp cli/contracts/regression/* "$fixtures/"
"$binary" validate "$fixtures/job.json"
"$binary" run "$fixtures/job.json" --save "$fixtures/old" --save-inputs
"$binary" test "$fixtures/job.json" --against "$fixtures/old" --key id
cp "$fixtures/amount.html" "$fixtures/offer.html"
"$binary" run "$fixtures/job.json" --save "$fixtures/new" --save-inputs
"$binary" diff "$fixtures/old" "$fixtures/new" --key id
"$binary" test "$fixtures/job.json" --against "$fixtures/old" --key id
```

The last test exits 3 because the same SKU changed from 49900 to 50190.
`diff` returns the old and new typed row, evidence IDs and a control of
`input`. It exits 0 on confirmed changes and 3 for unresolved sources.
`test` also exits 3 on any confirmed change. The `comparisonVersion: 1`
response is JSON. Both commands are read-only. For reference-only archives
approve original input directories with `--inputs` on test or
`--old-inputs` and `--new-inputs` on diff. A missing or corrupt saved
component fails replay before any comparison is returned.

- `validate` checks the same ordered job and all rules as run. It examines
  path metadata, refuses aliased names, hard links and special files and allows missing page
  files. It never reads page contents. `test` uses each baseline base URL
  when evaluating a current fixture. Both accept only local job inputs.
- Use a nonblank scalar that is unique per source. Reordering rows alone
  has no effect. `added`, `removed` and `changed` require complete,
  inputs and valid keys on both sides. A missing source, truncated capture,
  missing key or duplicate key prevents all removals for that source.
  Ambiguous non-key fields appear in `unresolvedRows` by identity. Other
  confirmed changes remain visible. At most 16 evidence references per
  side of a row are included. Check the truncation flags before expanding.
- Use `variant.html`, `missing.html` and `ambiguous.html` in place of
  `offer.html`, or substitute `events.html` for `listing.html`.
  On a fixed input a recipe edit is recorded as `rule`. If both input and
  rule change, `mixed` is inconclusive. Run the new rule on the original
  bytes and the original rule on the new bytes separately before attributing
  a change. Ignore timestamps and run IDs. Only explicit new saves create baselines.

For clients with a local process transport, see the
[offline MCP tools](mcp/README.md) for scoped captures and field evidence.

## Inspect a page before writing a rule

```sh
"$binary" inspect cli/contracts/v1/examples/a.html --sku NX1-256-BK
"$binary" inspect - --limit 6 --max-bytes 2048 < cli/smoke/offer.html
```

`inspect` reads a local file or stdin as inert HTML. It returns untrusted
suggestions in stable order with selector counts and optional numeric or date
excerpts. Choose and test the rule yourself. A fixed selector list covers
repeated rows, headings, links, dates and common price markers. Selectors
touching hidden or form inputs are suppressed. Scripts never run. Up to eight
JSON-LD blocks are inspected for simple Product objects with a single offer.
With an explicit SKU, EUR metadata can conflict with non-struck
`data-eur-cents` amounts whose enclosing `data-sku` or `data-offer` identifiers
all agree. A missing conflict flag is no guarantee of a correct price.

The default is 12 suggestions and 4,096 UTF-8 bytes including the newline.
The ranges are 1–24 and 256–16,384. Check `inputBytes` against the output
size. Exit 3 and `incomplete: true` indicate a truncated scan, an unreadable
metadata block, unsupported product structures or an exhausted scan or output
budget. There are no automatic follow-up requests. Files and stdin over
1,048,576 bytes fail preflight with exit 2 and `INVALID_LIMIT`.

## Evaluate a saved page

The shared [engine](engine/src/commonMain/kotlin/it/skrape/cli) evaluates
[v1 recipes](contracts/README.md#evaluating-one-recipe) over decoded HTML on
the JVM, macOS ARM64 and Linux x64. For example, pass the contents of
[offer.json](contracts/v1/examples/offer.json) and
[a.html](contracts/v1/examples/a.html) to this function.

```kotlin
import it.skrape.cli.Recipe
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

fun priceCents(rule: String, html: String): Long {
    val recipe = Recipe.parse(rule)
    val result = recipe.evaluate(html, baseUrl = "https://shop.example/products/")
    check(result.complete && result.diagnostics.isEmpty())
    return result.rows.single().getValue("price").jsonPrimitive.long  // 49900
}
```

Parse all recipes before processing a job. `RecipeException` reports a
preflight code and a JSON Pointer. Reuse an accepted recipe across documents.
Each evaluation uses the [standalone parser](../html-parser/README.md)
and returns ordered JSON rows and diagnostics. Pass the effective base
explicitly. An embedded `<base>` cannot replace it. URL conversion supports
HTTP(S) host names, IPv4 and bracketed hexadecimal IPv6 addresses. It makes
no network requests.

On [d.html](contracts/v1/examples/d.html), `variant` survives and `price`
is absent. The diagnostic reports `FIELD_COUNT` at `/fields/1`, row 1,
with 2 matches. Coverage is complete because every field was checked.
Always inspect diagnostics before using a value. Evidence is tracked in
[#413](https://github.com/skrapeit/skrape.it/issues/413).

### Engine limits

These are per-document preview limits for the decoded data. The host must
separately budget input bytes, serialized output, time and memory.

| What the engine counts | Maximum |
| --- | --- |
| Recipe, HTML and effective base in UTF-16 code units | 131,072 / 1,048,576 / 2,048 |
| Fields and Unicode code points per selector | 32 / 1,024 |
| Parsed elements including the document root and maximum depth below it | 4,096 / 96 |
| Rows and matches per field | 100 / 256 |
| Field checks and converted candidates | 1,024 / 4,096 |
| Unicode code points per scalar and in total, counting the longer of raw and converted | 4,096 / 65,536 |

Preflight also caps each selector at 64 occurrences of whitespace,
`:`, `>`, `+`, `~` and `(` combined. To bound work, the preview excludes
selectors containing `:matches`, `~=`, backslashes or multiple `:has(`
tokens. It also rejects combinations of `:has(` with `+` or `~` to avoid
repeated scans of following siblings. These checks include literal text. A run that hits a limit reports
`LIMIT_REACHED` and `complete == false`. Completed fields remain available.
The engine never clips a scalar or returns half a list.

Run the [shared tests](engine/src/commonTest/kotlin/it/skrape/cli) with
the commands below. Gradle embeds the checked-in contract examples in
the test binaries so the native targets and JVM compare the same inputs
with both the Kotlin API and the expected v1 rows and diagnostics.

## Test an executable

```sh
bash cli/smoke/check.sh "$binary"
```

This offline check measures the real `extract` command with a UTF-8 product
selector and records startup and peak RSS. The [contract tests](contracts/README.md#check-the-examples)
also cover invalid inputs, streaming, MCP, saved runs and regression checks.
See the [checkout workflow](../.github/workflows/cli-native.yml) for both hosts.

## Reuse a browser capture

See the [verified snapshot handoff](handoff/README.md) for plain stdin,
host-supplied metadata and reproducible local examples with Moli,
Lightpanda and Obscura. All three are optional.

## Keep the library independent

`cli/` has its own [settings](settings.gradle.kts), uses the repository
wrapper and version catalog and has no publishing plugin. The dependency
points from the CLI to the [standalone parser](../html-parser/README.md).
`:engine` consumes `it.skrape:skrapeit-html-parser` and its transitive DSL
through public APIs. `:app` uses [Clikt Core](https://ajalt.github.io/clikt/advanced/#core-module)
for command parsing and owns native input, output and process exit.

By default a composite build maps the published coordinates to the current
checkout. To use a [staged repository](../CONTRIBUTE.md#install-project-into-local-maven-repository),
add both flags to the build command. Only that repository can supply
`it.skrape` modules in this mode.

```sh
./gradlew -p cli -PskrapeitRepository="$PWD/build/maven-smoke-test" -PskrapeitVersion=2.0.0-rc.3 :engine:jvmTest
```

The native workflow checks the root publication task graph with
`./gradlew --dry-run publishToMavenLocal`. Existing library CI stages and
[verifies the publication inventory](../tools/verification/src/main/kotlin/it/skrape/verification/Publication.kt)
independently. The [combined workflow](../.github/workflows/native-contracts.yml)
can attest candidate files on an explicit master dispatch. Neither workflow
creates tags or publishes a release.
