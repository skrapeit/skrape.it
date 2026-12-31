# Convert an article to Markdown

**Snapshot only.** Use a [development build](../releases/snapshot.md)
that includes `it.skrape:skrapeit-markdown`. Add it to the JVM dependencies or
`commonMain.dependencies`, matching the version of your other skrape{it} modules.

```kotlin
implementation("it.skrape:skrapeit-markdown:2.0.0-SNAPSHOT")
```

The optional module includes the parser on [all 17 targets](install.md#packages-and-targets).
It reads the parsed tree without loading links, images or other resources.

## Read fields and Markdown together

Parse the saved HTML once. Select the article so that ordinary fields and the
Markdown come from the same part of the page.
If you do not know the layout, [inspect the main content](extractors.md#choose-the-main-article)
and accept or override the selection before formatting it.

```kotlin
import it.skrape.core.extract
import it.skrape.core.htmlDocument
import it.skrape.markdown.toMarkdown

data class Story(val title: String, val nextUrl: String, val markdown: String)

val page = htmlDocument(
    "<nav>Archive</nav><article><h1>Title</h1><p>Read <a href='/next'>next</a>.</p></article>",
    baseUri = "https://example.test/",
)
val article = page.findSingle("article")
val story = article.extract {
    Story(
        title = findSingle("h1").text,
        nextUrl = findSingle("a").absoluteUrl("href"),
        markdown = toMarkdown(),
    )
}
```

`story.title` is `Title` and `story.nextUrl` is `https://example.test/next`.
The heading and the resolved link appear in `story.markdown` together.

```markdown
# Title

Read [next](https://example.test/next).
```

Use `page.toMarkdown()` for the whole document. The
[portable consumer test](../../examples/published-kmp/src/markdownTest/kotlin/it/skrape/consumer/PublishedMarkdownTest.kt)
also shows how to reuse an existing extractor.

## Control the output

```kotlin
val withoutDestinations = article.toMarkdown(includeLinks = false, includeImages = false, maxLength = 20_000)
```

Links and images are enabled by default. The converter resolves relative URLs
against the document base and emits only absolute HTTP or HTTPS destinations.
For other URLs, it keeps link labels and uses image alt text. Set `includeLinks`
to `false` to keep just the link text. Set `includeImages` to `false` to drop
images and their alt text. A link that wraps multiple blocks uses one line
for its label, with spaces between blocks and no heading markers.

`maxLength` counts UTF-16 code units. It must be positive and defaults to the
maximum of 1,000,000. An invalid limit, output beyond the limit or nesting
deeper than 64 elements raises `IllegalArgumentException`.

## Supported HTML

The converter handles headings, paragraphs, `strong`, `em`, links, images,
nested ordered and unordered lists, block quotes, inline code, code blocks
with backtick fences and explicit `br` breaks.

It skips `head`, `nav`, `script`, `style`, `template`, `noscript`, `iframe`, `svg`
and elements with the `hidden` attribute. Other tags contribute their contents
without raw HTML. Tables flatten to text. The converter does not reproduce CSS
layout, emit pipe tables, guarantee CommonMark conformance or sanitize the HTML
that a Markdown renderer produces.
