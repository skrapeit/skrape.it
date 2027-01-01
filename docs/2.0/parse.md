# Parse and assert

Use [`skrapeit-html-parser`](../../html-parser/README.md) for decoded HTML and XML. It includes
CSS selectors and [extractors](extractors.md). For assertions like `toBe`, add
`skrapeit-assertions` or use [`skrapeit`](install.md), which includes both modules.

## Example of a link check

A page can contain a relative URL. Give the parser the original page address
so it can resolve the link. This check also verifies the link text.

```kotlin
import it.skrape.core.htmlDocument
import it.skrape.matchers.toBe

val link = htmlDocument(
    """<article><a href="/news">Read more</a></article>""",
    baseUri = "https://example.org/",
) {
    "article a" {
        text toBe "Read more"
        absoluteUrl("href")
    }
}
```

The result in `link` is `"https://example.org/news"`. `htmlDocument` takes a decoded string. For XML, use
`xmlDocument("<Feed><Item /></Feed>")` from `it.skrape.core` to apply XML parsing rules.
Use your platform's I/O to read and decode files or streams before parsing.

## Required and optional elements

Choose how to handle missing content at each lookup. For example, an article can require a
headline, have an optional author and contain any number of tags.

```kotlin
import it.skrape.core.htmlDocument
import it.skrape.matchers.toBeNotPresent

val article = htmlDocument("<article><h1>News</h1></article>").findSingle("article")
val headline = article.findFirst("h1").text                   // "News"
val author = article.findFirstOrNull(".author") { text } ?: "Unknown"
val tags = article.findAll(".tag").map { it.text }           // emptyList()
val date = article.findFirstOrNull("time")?.attribute("datetime")
article.findAll(".error").toBeNotPresent
```

| Lookup | No matches | Several matches |
| --- | --- | --- |
| `findAll` | Empty list | All matches in document order |
| `findFirst` / `findLast` | `ElementNotFoundException` | First / last match |
| `findFirstOrNull` / `findLastOrNull` | `null` | First / last match |
| `findSingle` | `ElementNotFoundException` | `IllegalArgumentException` |
| `findSingleOrNull` | `null` | `null` |

These lookups also work in tag and CSS blocks, for example
`article.selection(".author") { findFirstOrNull { text } }`. An optional lookup skips its
block when there is no match. Invalid selectors and errors inside the block still surface.
Use `findByIndexOrNull(1, "p")` for the optional second paragraph or `findByIndex(1, "p")`
when it is required. `parentOrNull` handles elements without a parent.

`attribute("title")` returns `null` for a missing attribute and `""` for `title=""`.
HTML tag and attribute names are case-insensitive. XML preserves case for
both names, including namespace prefixes. In `xmlDocument`, `findAll("Item")`
and `findAll("item")` select different element types.

## Links and images

Use `links` and `images` for every occurrence. To keep just the first occurrence of each
pair, use `distinct()`. To keep one entry per URL regardless of its label, use `distinctBy`.

```kotlin
import it.skrape.core.htmlDocument
import it.skrape.selects.links

val page = htmlDocument(
    """
    <a href="/1">Read</a><a href="/2">Read</a><a href="/1">Read</a>
    <img alt="Logo" src="a.png"><img alt="Logo" src="b.png"><img alt="Logo" src="a.png">
    """.trimIndent(),
)
val allUrls = page.links.map { it.url }             // [/1, /2, /1]
val uniqueLinks = page.links.distinct()              // Read + /1, Read + /2
val allImages = page.images                         // three occurrences
val uniqueImages = page.images.distinct()             // Logo + a.png, Logo + b.png
val byUrl = page.findAll("a[href]").links.distinctBy { it.url }
```

`Link(text, url)` uses visible text and the original `href` on any element with that
attribute, including `<link>`. Select `a[href]` to limit the result to anchors.
`Image(altText, url)` uses `img[src]` and distinguishes missing alt text (`null`) from an
empty alt (`""`). Relative URLs stay relative. Use `absoluteUrl("href")` or
`absoluteUrl("src")` on the element to resolve them against the document base URI.
Resolution ignores surrounding ASCII spaces. For example, `href=" https://other.test/x "`
resolves to `https://other.test/x`, while `attribute("href")` retains both spaces.

The same properties work on a document, an element and a list of selected elements.
For lists, import the corresponding extensions from `it.skrape.selects`. Each selected
subtree includes its root. Overlapping subtrees visit the same DOM node only once.
Visit all occurrences with `page.links.forEach { link -> println(link.url) }` or
`page.images.forEach { image -> println(image.altText) }`.

## Assertions on optional content

| Expectation | Missing value | Present but empty |
| --- | --- | --- |
| `attribute("title") toBe null` | Passes | Fails |
| `attribute("title") toBe ""` | Fails | Passes |
| `attribute("title") toNotContain "draft"` | Fails | Passes |
| `findFirstOrNull("p").toBePresent` | Fails | Passes for `<p></p>` |
| `findAll(".error").toBeNotPresent` | Passes for zero matches | Fails even for an empty element |

Both `toContain` and `toNotContain` require text. The string `"null"` is ordinary text.
Media type checks against `ContentType` also require a header, including `toBeNot`.
Use `contentType toBe null` to check for an absent header. A present but empty header
passes `toBeNot` and fails `toBe` and `toContain` for any listed media type. A mismatch raises an
`AssertionError`. The optional kotlinx.html matchers require an element even when
checking for empty inner markup.

## Match markup with kotlinx.html

Add `it.skrape:skrapeit-assertions-kotlinx-html:2.0.0-rc.3` to your test dependencies.
This optional module brings in the kotlinx.html DSL. Use `toMatchHtml` for the selected
element or `toHaveInnerHtml` for its contents.

```kotlin
import it.skrape.core.htmlDocument
import it.skrape.matchers.toHaveInnerHtml
import it.skrape.matchers.toMatchHtml
import kotlinx.html.div
import kotlinx.html.id
import kotlinx.html.span

val card = htmlDocument("""<div class="bar foo" id="xx"><span>Hello</span></div>""").findFirst("div")
card toMatchHtml {
    div("foo bar") {
        id = "xx"
        span { +"Hello" }
    }
}
card toHaveInnerHtml { span { +"Hello" } }
```

The matchers ignore attribute order and compare class names as a set. Child order, text
including whitespace, and other attribute values must match. Passing a missing element
from `findFirstOrNull` to a matcher raises an assertion error, even for empty expected content.
