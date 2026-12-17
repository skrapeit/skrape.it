# HTML parser conformance

Run the following from the repository root with the build JDK, Python 3.10+ and Node.js. The test only needs local artifacts after Gradle has resolved the build. The CI job runs on Ubuntu with JDK 25. When overriding `-PVERSION_NAME` in Gradle, export the matching `VERSION_NAME` for this command.

```sh
./gradlew :html-parser:jvmJar :dsl:jvmJar
python3 -B tools/parser-conformance/run.py
```

[suites.tsv](suites.tsv) pins paths, Git blob IDs and byte counts of the [html5lib tokenizer](https://github.com/html5lib/html5lib-tests/tree/master/tokenizer) and [WPT tree](https://github.com/web-platform-tests/wpt/tree/master/html/syntax/parsing/resources) fixtures. The 76 inputs live in [fixtures.zip](inputs/fixtures.zip) so the suite runs offline. The runner verifies the exact member list and checks every size and blob ID before decoding. Inspect individual cases with `unzip -p tools/parser-conformance/inputs/fixtures.zip wpt/tests1.dat`. For an update, unpack into an empty directory, replace the reviewed files, then run `LC_ALL=C zip -X -9 fixtures.zip tokenizer/*.test wpt/*.dat` there and replace the old archive. Review the manifest diff alongside the upstream changes.

Keep the upstream [html5lib](inputs/tokenizer/LICENSE) and [WPT](inputs/wpt/LICENSE.md) notices with them. Preserve bytes, including CR, NUL, trailing spaces and unpaired surrogate escapes. When updating a suite, review its format, paths, counts and new failures before updating the manifest.

- `corpus.py` expands the tokenizer states and decodes fragment contexts. The Java probe uses the internal parser before the scraping API exposes template content to selectors. It sends UTF-16 code units to preserve malformed input.
- `projection.py` joins adjacent text, uses UTF-16 attribute ordering and keeps namespace and template boundaries. The runner compares normal and diagnostic output, all HTML tokenizer diagnostics and explicit WPT `#new-errors`. Legacy human-readable tree errors are outside this assertion.
- 7,046 HTML tokenizer cases, 1,959 trees with scripting off and 1,939 trees with scripting enabled but without execution run on the parser alone. These tree counts overlap. Four XML character conversions are checked separately.
- Six additional scripting-enabled inputs use `ScriptProbe` and `host.mjs`. The host executes **only reviewed, pinned fixtures**. It supports attribute changes, moving nodes and inserting markup at a script boundary. It has no persistent JS environment, browser event loop or network loader. The Node VM is not a security sandbox. Never feed untrusted pages to this driver. Review the JavaScript, including generated scripts, before changing `script-inputs.sha256`.

The fixture corpus, Java driver and Node process are test infrastructure only. They are outside all runtime source sets.
