# Which vacancies appeared since the last complete check?

The experimental `listing` command compares rows across a short, explicit chain of pages.
Use it when the site supplies a stable vacancy ID and an unambiguous end marker.
Use `extract` for one document. Neither command infers page numbers or clicks a button.

## Try it offline

Set `binary` to an absolute path to the [local build](../README.md#build-and-try-it).
In a new directory, save a v1 recipe and the two capture manifests beside their pages.

```sh
cat > jobs.json <<'EOF'
{"recipeVersion":1,"selector":"article","expectRows":"many","fields":[
  {"key":"id","attr":"data-id","css":"","expect":"one"},
  {"key":"title","css":"","expect":"one"}
]}
EOF
cat > old.json <<'EOF'
{"listingVersion":1,"start":"https://careers.example/jobs","pages":[
  {"url":"https://careers.example/jobs","file":"old.html"}
]}
EOF
cat > now.json <<'EOF'
{"listingVersion":1,"start":"https://careers.example/jobs","pages":[
  {"url":"https://careers.example/jobs","file":"one.html"},
  {"url":"https://careers.example/jobs?page=2","file":"two.html"}
]}
EOF
echo '<article data-id="10">Editor</article><article data-id="11">Engineer</article><span id="end"></span>' > old.html
echo '<article data-id="12">Designer</article><article data-id="11">Engineer</article><a rel="next" href="/jobs?page=2">More</a>' > one.html
echo '<article data-id="11">Engineer</article><span id="end"></span>' > two.html
"$binary" listing --recipe jobs.json --key id --next 'a[rel=next]' --end '#end' \
    --against old.json --captures now.json
```

The two complete scans show one addition (12), one removal (10) and two observations
of the same engineer (11). Set aside `two.html` and rerun. Exit 3 and
`comparison: "partial"` now accompany just the addition. A missing page cannot
prove that the editor vacancy closed. An incomplete baseline suppresses all changes.

## Reading the result

- Omit `--against` to scan once. Both sides use the same start URL, recipe and
  selectors. The manifest maps approved URLs to simple local filenames. Its order
  has no effect. Only linked pages are read. Missing files never trigger a download.
- Each scan records visited URLs, SHA-256 digests of decoded HTML, one-based row
  positions, key evidence and a digest of each observed row. Resolve `page1/2/id/1`
  within that scan against page 1, row 2 and the first match of field `id`.
  Preserve the source HTML for replay. Results can contain private job data.
- The scalar key identifies the row even if it moves to another page. Identical
  repetitions share a row. Conflicting values for an ID exclude that ID, keep
  the two observation digests and make the scan partial. An unresolved row with
  a readable ID also excludes that ID. A bad row leaves other finished observations
  intact. The same keyed comparison
  as `diff` classifies added, changed and removed rows.
- A complete scan includes `count`. Incomplete coverage omits it and gives a reason.
  Only trust an unchanged result when both scans completed. Exit 0 means complete
  coverage of the declared chain, exit 2 a preflight error and exit 4 a failed output. A selector or marker
  that stopped describing the site can still mislead a complete scan. Review both
  against fixtures whenever the layout changes.

## HTTP and limits

With the [HTTP build](README.md), replace `--captures now.json` with
`--url https://careers.example/jobs --allow-network` and supply an actual approved
public origin instead of the example domain. Grant only public paths. Every step
requires either exactly one matching `a[rel=next]`, `a#id` or `a.class` link or
exactly one terminal ID marker, never both. Resolution uses the current page URL.
The public HTTP policy still applies. Only the exact starting origin and simple
ASCII paths with an optional numeric `?page=N` (up to six digits) are supported.
Redirects, fragments, other queries, cycles and arbitrary links cannot advance the scan.

Each scan accepts four pages and 128 KiB of decoded HTML in total, up to 64 KiB
per page. HTTP checks robots before every page and makes at most eight requests,
each subject to the separate transport limit in `capabilities` (4 MiB). The
remaining decoded HTML budget applies before accepting each page for extraction. The 20 s monotonic budget
also covers navigation. Lower it with `--timeout-ms`. The CLI checks elapsed time
between local operations and gives HTTP the remaining budget. The output cap is 8 MiB.

[The packaged fixture](listings.py) compares captures and HTTP, including an empty
terminal page, a closed vacancy, order changes, a failed page and policy denials.
On macOS ARM64 the two-page example used four GETs including robots, 184 decoded
HTML bytes and about 2.7 KiB of result JSON with the baseline. This is a synthetic
compatibility check. Pagination stays experimental pending broader site and cost data.
