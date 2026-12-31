# Round-trip a Studio extraction mapping

`studio-data-v1` is an offline reference example for the
[public extraction request](https://docs.skrape.it/cloud). Use it for
simple, repeated HTML rows such as offers with explicit data attributes.
The converter never requests the URL, publishes a feed or updates an
existing one. It requires the [contract test environment](../README.md).
It ships with the examples, outside the native command.

## Try it locally

[Install skrape](../../../docs/cli/first-job.md#install) and run from the repository root.
Use a new private directory for the files.

```sh
work=$(mktemp -d)
python=cli/contracts/build/venv/bin/python
profile=cli/contracts/studio_profile.py
fixtures=cli/contracts/studio
"$python" "$profile" import < "$fixtures/request.json" > "$work/binding.json"
"$python" -c 'import json,sys; print(json.dumps(json.load(sys.stdin)["recipe"]))' \
  < "$work/binding.json" > "$work/recipe.json"
skrape extract "$fixtures/page.html" --recipe "$work/recipe.json" > "$work/local.json"
"$python" "$profile" export < "$work/binding.json" > "$work/request.json"
```

[The request](request.json) selects articles with **both** attributes.
The second article lacks a price and falls outside the declared row set.
The third article has a present, empty price. [The expected result](result.json)
keeps the empty string, repeated SKU, order and leading zeros. Import
retains the URL alongside the recipe. A recipe alone cannot identify
the original source. Export the binding after review. Explicit string
types and the default string type have the same meaning.

Unsupported definitions fail with exit 2 and a pointer relative to the
request or recipe. For instance changing a price to `uint` fails at
`/fields/1/type`. Never insert a presence guard to force compatibility.
Doing that would silently remove rows from the original extraction.

## Compatibility for v1

| Topic | Compatible inputs and checks | Reason to reject other cases |
| --- | --- | --- |
| Rows | One lower-case article, div, section, li or tr tag followed by one to ten distinct lower-case data attribute presence guards. Selector length up to 150 ASCII characters. Use `expectRows: "many"`. | A first or last filter, a fixed row count or a different selector can change which rows pass. |
| Fields | One to ten unique ASCII names starting with a letter, at most 41 letters, digits, hyphens or underscores. Empty field CSS selects the row itself exactly once. | A first descendant can hide duplicate matches. Optional or list cardinality changes the output shape. |
| Values | Read an explicitly guarded data attribute with a name of at most 128 characters as a string. Preserve empty strings. | Missing fields can become empty in Studio. The CLI can instead report missing attributes. Text and numeric conversions are excluded. Studio resolves href and src automatically and can fall back to the raw attribute. CLI URL conversion is explicit and can fail. |
| Input | Supply identical, well-formed static UTF-8 HTML to both engines. Use public HTTPS sources without credentials, queries or fragments. | The URL is descriptive. Studio can remove script, style, noscript and template elements before selection. Acquisition, rendering and repair of malformed HTML can change the document. |
| Limits | Both outputs must be complete, in the same order, with at most 100 rows and 1,500 UTF-16 units per cell. The example also caps ASCII-escaped compact row JSON at 150,000 characters. | Reject truncated responses, partial CLI coverage, differing rows or failed fields. The CLI also enforces its [own limits](../../README.md) including 1,048,576 bytes of input. |

Conversion preserves the mapping under these preconditions. Always check
the two complete results for each approved snapshot. The example function
`verify(binding, local, studio)` takes one CLI source record and a Studio
response. It validates the v1 source record and Studio envelope, compares all rows and returns a count. The example uses a synthetic elapsed time. It cannot prove that
two independently fetched pages are the same or recover missing evidence.
Keep the CLI archive to retain evidence. The packaged-command test compares
against the pinned response without credentials or network access.

## Boundaries

A local recipe reads a supplied document. Studio can schedule a feed,
render a page or deliver results after separate authorization. A
[read-only feed via MCP](https://docs.skrape.it/mcp) exposes stored rows
to a client. None of these permissions follow from the mapping. Do not
include keys, schedules, delivery settings, custom code, actions or
browser state. No service changes are needed for this example. Supporting
a wider profile would require explicit checks for match counts, missing
values, conversions, preprocessing and consistent truncation reporting
on both sides before enabling those rules.
