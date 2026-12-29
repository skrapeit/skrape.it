# M3 · Structured data and Markdown

[Library roadmap](README.md) · [Milestone on GitHub](https://github.com/skrapeit/skrape.it/milestone/11) · [Tracking issue #451](https://github.com/skrapeit/skrape.it/issues/451)

Extract product metadata, schedules and article content from a saved page, an HTTP response or a browser
snapshot with shared Kotlin rules.

**Completion criteria**

Portable examples recover the right product variant, a schedule with merged cells and a readable article.
Optional formats add no required runtime dependency to the standalone parser.

**Scope**

5 work items, 17–32 estimated engineering days. Each item includes its tests and documentation.

[Parser](../../html-parser/README.md) · [Extractor guide](../2.0/extractors.md) · [CLI inspection #415](https://github.com/skrapeit/skrape.it/issues/415)

## B06 Read canonical URLs, Open Graph and other page metadata in common Kotlin

[#457](https://github.com/skrapeit/skrape.it/issues/457) · P1 · 2–4 days · Can start independently · Unblocks [B07](page-data.md#b07-expose-json-ld-blocks-and-optional-typed-decoding)

Build a link preview from one parsed page. Let callers see where each value came from when the page
contains competing declarations.

**Acceptance criteria**

- [ ] Cover title, description, author, canonical URL, Open Graph, social card fields, icons and
      alternate languages. Resolve relative URLs against the document base and define duplicate and
      empty-value handling.
- [ ] Keep repeated fields such as images ordered. Test a malformed head, conflicting canonical links,
      absent values, a redirected page and a rendered document with changed metadata.
- [ ] Exercise the same extractor over saved HTML, HTTP and a rendered snapshot. Keep the implementation
      and fixtures portable with no automatic network requests.

## B07 Expose JSON-LD blocks and optional typed decoding

[#458](https://github.com/skrapeit/skrape.it/issues/458) · P1 · 4–7 days · Requires [B06](page-data.md#b06-read-canonical-urls-open-graph-and-other-page-metadata-in-common-kotlin) · Unblocks [B22](scale-and-output.md#b22-publish-the-verified-browser-and-extraction-support-matrix)

An offer can describe an accessory or a different size. Give Kotlin callers the original structured data
and enough information to choose a matching entity.

**Acceptance criteria**

- [ ] Collect all JSON-LD script blocks in order without executing them. Keep raw text and block
      positions available when decoding fails. Cover arrays, multiple entities, @graph, unknown types and
      malformed input.
- [ ] Provide optional bounded JSON decoding and a typed product or event example. Keep the parser
      dependency graph unchanged and never fetch remote contexts. Document the supported subset of
      JSON-LD.
- [ ] Test a stale price, a variant mismatch and a missing field alongside a valid block. Show an
      explicit selection rule and a visible conflict. Reuse fixtures with
      [CLI inspection #415](https://github.com/skrapeit/skrape.it/issues/415).

## B08 Extract HTML tables as stable rows with named columns

[#459](https://github.com/skrapeit/skrape.it/issues/459) · P2 · 4–7 days · Can start independently · Unblocks [B22](scale-and-output.md#b22-publish-the-verified-browser-and-extraction-support-matrix)

A merged day or venue cell should not shift the remaining prices or showtimes onto the wrong rows.

**Acceptance criteria**

- [ ] Define a bounded grid for header groups, rowspan, colspan, blank cells, nested tables and malformed
      spans. Limit projected dimensions before allocating cells.
- [ ] Support indexed and header-based lookup with explicit rules for missing or duplicate headings.
      Demonstrate mapping the result into typed Kotlin records.
- [ ] Cover a timetable and a ranking in common tests. Add an optional CSV export example with quoting,
      multiline cells and an explicit spreadsheet formula policy.

## B09 Convert a selected document or subtree to Markdown

[#460](https://github.com/skrapeit/skrape.it/issues/460) · P2 · 4–8 days · Can start independently · Unblocks [B10](page-data.md#b10-identify-the-main-article-and-explain-ambiguous-selections)

A reader should be able to keep one article with its links and code while omitting navigation, scripts
and unrelated page chrome.

**Acceptance criteria**

- [ ] Offer Markdown as an optional portable dependency. Handle headings, paragraphs, emphasis, links,
      images, nested lists, quotes, code fences and whitespace. Document unsupported structures and HTML
      handling.
- [ ] Resolve destinations with the document base, constrain unsafe link schemes and allow callers to
      omit links and images. Test escaping, malformed markup, non-ASCII text and output limits.
- [ ] Check golden outputs for a whole document and a selected article on supported targets. Verify that
      Markdown and ordinary fields come from the same captured HTML without loading resources.

## B10 Identify the main article and explain ambiguous selections

[#461](https://github.com/skrapeit/skrape.it/issues/461) · P2 · 3–6 days · Requires [B09](page-data.md#b09-convert-a-selected-document-or-subtree-to-markdown) · Unblocks [B22](scale-and-output.md#b22-publish-the-verified-browser-and-extraction-support-matrix)

A documentation reader may know the page URL without knowing its layout. Offer an explicit heuristic for
choosing the main block and preserve the option to select it manually.

**Acceptance criteria**

- [ ] Prefer an explicit selector. For automatic selection, compare semantic landmarks, text density and
      navigation links with deterministic tie breaking. Return the selected element and an understandable
      reason or ambiguous outcome.
- [ ] Evaluate saved articles, documentation, multi-column pages, short pages, paywalls and pages without
      an article. Keep content selection separate from Markdown formatting.
- [ ] Publish fixture-level results and failure examples. Document how callers can inspect, override or
      reject the selection before extracting text or Markdown.
