# From HTML to Kotlin objects

Build a reading list from [Hacker News](https://news.ycombinator.com/). Each headline can
have a second link that filters by site. Discussions may have only a relative link. Selecting
every anchor would mix those links with votes, navigation and comments.

[Run the JVM project](README.md) with `2.0.0-rc.3` or use the [parser alone](install.md)
for the offline examples. The [portable test](../../html-parser/src/commonTest/kotlin/it/skrape/examples/FrontPageTest.kt)
checks the mapping, including missing and malformed rows.

## Start with one selector

```kotlin
import it.skrape.fetcher.skrape

suspend fun main() {
    val headlines = skrape("https://news.ycombinator.com/") {
        ".titleline > a" { eachText }
    }
    headlines.take(5).forEach(::println)
}
```

`>` selects the direct child and skips the nested site link. `eachText` collects the text
in page order. `take(5)` limits the printed list. The request still fetches the whole page.

## Choose the text to extract

Use `text` for normalized prose and `wholeText` to preserve whitespace and
explicit breaks. To reproduce a browser's `element.textContent`, use
`textContent`. It includes script and style data and skips comments and the
contents of HTML `<template>` elements. You can still select elements inside
a template and read their text directly.

```kotlin
import it.skrape.core.htmlDocument

val label = htmlDocument("<span>AB<br>12</span>").findSingle("span")
check(label.wholeText == "AB\n12")
check(label.textContent == "AB12")
```

## Develop against saved HTML

Start a fresh file with this simplified sample. It has the same structure as the live page
and stable values you can assert without a network connection.

```kotlin
import it.skrape.core.extract
import it.skrape.core.extractor
import it.skrape.core.htmlDocument
import it.skrape.selects.html5.a
import it.skrape.selects.html5.span

val base = "https://news.ycombinator.com/"
val html = """
    <a href="newest">new</a>
    <span class="titleline">
      <a href="https://kotlinlang.org/">Kotlin</a>
      <span class="sitebit">(<a href="from?site=kotlinlang.org"><span class="sitestr">kotlinlang.org</span></a>)</span>
    </span>
    <span class="titleline">
      <a href="item?id=42">Ask HN: What are you building?</a>
    </span>
""".trimIndent()
val page = htmlDocument(html, baseUri = base)
```

## Map one story at a time

Append these declarations. An `extractor` describes a mapping. It runs when you pass it
to a lookup or call `extract` on a document or element.

```kotlin
data class Story(val title: String, val url: String, val site: String?)

val story = extractor {
    Story(
        title = a { text },
        url = a { absoluteUrl("href") },
        site = ".sitestr" { textOrNull },
    )
}

val frontPage = extractor { ".titleline" { each(story) } }

fun main() {
    val stories = page.extract(frontPage)
    check(stories.first() == Story("Kotlin", "https://kotlinlang.org/", "kotlinlang.org"))
    check(stories.last().site == null)
    check(stories.last().url == "https://news.ycombinator.com/item?id=42")
    println(stories)
}
```

`a { text }` reads the first anchor inside **this** headline. `absoluteUrl("href")` resolves
relative links against the page URL. `textOrNull` preserves a missing site as `null`.
Collecting all titles and sites separately and zipping the lists would lose that association.

A named `Extractor<Story>` is a Kotlin function with a `DomTreeElement` receiver. For a single
row, `page.findFirst(".titleline").extract(story)` reuses it.

## Keep the link to more stories from each site

The second anchor is useful if you want to follow a publication. Keep the link and
domain together in an optional object. Add these declarations to the same file.

```kotlin
data class Source(val domain: String, val moreStories: String)

val source = extractor { Source(".sitestr" { text }, a { absoluteUrl("href") }) }
val readingList = page.extract {
    ".titleline" {
        each { a { text } to ".sitebit" { findFirstOrNull(source) } }
    }
}
```

The first entry pairs `Kotlin` with a link to `https://news.ycombinator.com/from?site=kotlinlang.org`.
The discussion has no `.sitebit`, so its source is `null`. If a site is present but its
required domain is missing, the mapping still fails.

## Choose a selector style

A tag, a CSS string and configured filters can describe the same selection.
Use the inline form when you only need the mapping once.

```kotlin
fun readInline() = page.extract {
    span {
        withClass("titleline")
        each {
            Story(a { text }, a { absoluteUrl("href") }, ".sitestr" { textOrNull })
        }
    }
}

val titles = page.extract { span(".titleline") { a { eachText } } }
val headlines = page.extract { ".titleline > a" { eachText } }
```

Here `titles` includes the site link as well as each headline. A nested selector narrows
the search to descendants. `each` starts a new scope per match. Use `each { … }` when you
need properties of the individual element such as `tagName` or its own attributes.

- `withClass("story", "featured")` requires both classes. Pass one token per argument.
- `withAttribute("href")` checks presence, including an empty value. Use
  `withAttribute("lang", "en")` for an exact, case-sensitive value match.
  Spaces, quotes and backslashes in the value are literal. A filter for
  `""` matches only an attribute that is present and empty.
- `"article, aside" { "a, p" { eachText } }` keeps both alternatives inside the parent scope.
- For a subset, `".titleline" { findAll { take(5).map(story) } }` maps only the first five rows.

## Decide what a missing value means

| Inside a selector | No match | One empty element | Several matches |
| --- | --- | --- | --- |
| `text` | Throws | `""` | First text |
| `textOrNull` | `null` | `""` | First text |
| `eachText` | `[]` | `[""]` | One string per match |
| `attribute("title")` | Throws | `null` if missing | First element’s attribute |
| `absoluteUrl("href")` | Throws | `""` if missing or unresolvable | First resolved URL |

Use `findFirst { ownText }` for text owned by the node, or `findAll { text }` for combined
text. An empty attribute stays `""`. For a fallback on missing **and** blank text use
`".sitestr" { textOrNull }?.takeIf { it.isNotBlank() } ?: "HN"`.

## Choose how many objects to read

| Inside `".titleline" { … }` | No match | Several matches |
| --- | --- | --- |
| `each(story)` | Empty list | All in document order |
| `findFirst(story)` / `findLast(story)` | Throws | First / last |
| `findFirstOrNull(story)` / `findLastOrNull(story)` | `null` | First / last |
| `findSingle(story)` | Throws | Throws |
| `findSingleOrNull(story)` | `null` | `null` |
| `findByIndex(1, story)` | Throws | Second, indexed from zero |
| `findByIndexOrNull(1, story)` | `null` | Second, or `null` if missing |

Required misses throw `ElementNotFoundException`. Multiple matches for `findSingle` throw
`IllegalArgumentException`. Optional lookups skip the block on a miss. Invalid CSS and
exceptions inside a mapping still propagate. To catch a page redesign, check
`stories.isNotEmpty()` if your feed should always contain rows.

## Fetch a page

Add these imports to the file with the mapping. Use the main `skrapeit` dependency.

```kotlin
import it.skrape.fetcher.extract
import it.skrape.fetcher.response
import it.skrape.fetcher.skrape

suspend fun latest() = skrape(base, frontPage)

suspend fun checked(pageUrl: String) = skrape {
    request {
        url = pageUrl
        headers { "Accept-Language" to "en" }
    }
    response { check(status.code == 200) }
    extract(frontPage)
}
```

The status check and extraction share one request. Relative links use the final URL after
redirects. Each HTML projection parses the body again. Group related fields in a single
mapping. See [HTTP requests, caching and failures](fetch.md).

## Render a page

Hacker News serves these links in the initial response. If another source inserts the
same markup with JavaScript, keep the extractor and change how you obtain the page.
Add a [browser adapter](browser.md) and these imports.

```kotlin
import it.skrape.browser.BrowserBackend
import it.skrape.browser.extract
import it.skrape.browser.skrape

suspend fun rendered(browser: BrowserBackend, pageUrl: String) = skrape(browser) {
    request {
        url = pageUrl
        actions { waitFor(".titleline > a") }
    }
    extract(frontPage)
}
```

The browser overload reads the rendered HTML even without HTTP metadata. Use `response { url }`
or `response { navigation?.status }` for the final URL or optional status.
[Try an example that needs a click](../../browser/dom/README.md).

## Read a link preview

The development build of `skrapeit-html-parser` includes the portable `pageMetadata` extractor.
Use it with a saved page and supply the page URL when you have one.

```kotlin
import it.skrape.core.extract
import it.skrape.core.htmlDocument
import it.skrape.core.pageMetadata

val saved = """
    <title>Lunch menu</title>
    <link rel="canonical" href="today">
    <meta property="og:image" content="soup.png">
    <meta property="og:image" content="tart.png">
    <link rel="alternate" hreflang="de" href="/de/heute">
""".trimIndent()
val preview = htmlDocument(saved, baseUri = "https://food.example/en/menu").extract(pageMetadata)
val headline = preview["og:title"].firstOrNull()?.value ?: preview.title
val images = preview["og:image"].mapNotNull { it.url }
val german = preview.alternateLanguages.firstOrNull { it.language == "de" }?.url

fun main() {
    check(headline == "Lunch menu")
    check(preview.canonicalUrl == "https://food.example/en/today")
    check(images == listOf("https://food.example/en/soup.png", "https://food.example/en/tart.png"))
    check(german == "https://food.example/de/heute")
}
```

With the [HTTP client](fetch.md), use `skrape(pageUrl, pageMetadata)`. In a
[browser block](browser.md), call `extract(pageMetadata)` after configuring the actions.
Both use the final page URL after redirects. A document's `<base href>` also applies.
The extractor reads the supplied tree and never loads an image or follows a link.
Check the scheme and destination yourself before using an extracted URL.

- Only direct children of the first parsed `head` count. This uses the parser's recovered tree
  for malformed HTML and excludes template contents. Missing or blank values are skipped.
- `title`, `description` and `author` return the first nonblank value or `null`.
  `canonicalUrl` returns the first resolvable canonical link or `null`.
  To check conflicts, inspect `preview["canonical"]`. All lookup keys are case-insensitive.
- `entries` keeps repeated declarations in document order, including identical images.
  Each entry has a normalized `key`, decoded `value`, and the zero-based
  `headIndex` among all element children. Surrounding ASCII padding is trimmed.
  Nonbreaking spaces in URLs remain part of the reference, as in `absoluteUrl`.
  `keyAttribute` identifies `rel`, `property` or `name` and is null for a title.
  The title's whitespace is normalized.
- For `meta` elements, a recognized `property` takes precedence over `name`.
  Use the full Open Graph or Twitter card key, for example `preview["twitter:card"]`.
  `url` resolves Open Graph page, image, audio and video URLs, as well as Twitter page,
  image, player, stream and app URLs. Text and unresolved references have a null `url`.
- `icons` includes `icon`, `apple-touch-icon`, `apple-touch-icon-precomposed` and `mask-icon`.
  `alternateLanguages` keeps alternate links with a nonblank `hreflang` as `language`, including
  `x-default`. Each recognized relation on one link contributes once.

## Inspect JSON-LD offers

A shop can show **499.00 EUR** for the selected SKU while its structured data
still says **489.00 EUR**. Keep the script and its position so that you can
explain the discrepancy even if a different block agrees with the page.

The [development build](../releases/snapshot.md) includes `jsonLdBlocks` in
the standalone parser. Reading the raw blocks requires no JSON library.

```kotlin
import it.skrape.core.extract
import it.skrape.core.htmlDocument
import it.skrape.core.jsonLdBlocks

val page = htmlDocument("""
    <script>/* application code */</script>
    <main data-sku="sku"><b data-eur-cents="49900">499</b></main>
    <script type="application/ld+json">
      {"@type":"Product","sku":"sku","offers":{"price":"489.00","priceCurrency":"EUR"}}
    </script>
    <script type="application/ld+json">{bad</script>
""".trimIndent())
val blocks = page.extract(jsonLdBlocks)
check(blocks.map { it.scriptIndex } == listOf(1, 2))
check(blocks.last().raw == "{bad")
```

The extractor visits scripts in parsed order, including those inside templates.
Selecting a subtree limits the search to that element and its descendants.
`scriptIndex` starts at zero and counts **all** scripts in that scope. Media
type matching ignores ASCII case, surrounding HTML whitespace and parameters after
the semicolon. `raw` keeps the parser's script text, including whitespace,
duplicates and empty blocks. The extractor runs no code and follows no `src`.

### Decode one block at a time

Supply a strict JSON decoder if you need typed values. For example, add
`implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")`
to your application and import `kotlinx.serialization.json.Json`.

```kotlin
val first = blocks.first().decode(
    maxLength = 16_384,
    maxDepth = 16,
    decoder = Json::parseToJsonElement,
)
```

The limits apply before the decoder runs. Each block allows up to 1,000,000
UTF-16 code units and 64 nested objects or arrays by default. You can lower
both limits. Limit violations throw `IllegalArgumentException`. The decoder
validates JSON and its errors propagate to the caller. Handle those failures
per block to keep other results. Bound the page separately when fetching it.

The [typed product example](../../examples/published-kmp/src/commonTest/kotlin/it/skrape/consumer/PublishedJsonLdTest.kt)
reads a root object or array and one level of `@graph` arrays. It keeps
malformed and oversized blocks for inspection. It maps only `Product` objects
with the selected SKU, one offer, consistent identifiers and a EUR price
string with two decimal places. It converts prices to cents and flags each
disagreement with the selected page price. It compares only when exactly one
current price is identifiable from the shop's markup. It excludes hidden or
stale nodes and conflicting identifiers on the price or its ancestors.
This is a markup rule and does not evaluate CSS. Unknown entities, other
variants and incomplete offers cannot override the selected price.

This example reads JSON fields directly. It does not expand terms, resolve
references or fetch remote `@context` documents.

## Turn the result into JSON

With [kotlinx.serialization](https://kotlinlang.org/docs/serialization-get-started.html),
add `kotlin("plugin.serialization") version "2.5.0"` to the quickstart’s plugins and
`implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")` to dependencies.
Import `kotlinx.serialization.Serializable` and `kotlinx.serialization.json.Json`, annotate
`Story` with `@Serializable` and print `Json.encodeToString(page.extract(frontPage))`.

```json
[
  {"title":"Kotlin","url":"https://kotlinlang.org/","site":"kotlinlang.org"},
  {"title":"Ask HN: What are you building?","url":"https://news.ycombinator.com/item?id=42","site":null}
]
```

## Adapt HTML characters for XML

Use `xmlDocument(xml)` for XML input and preserve case, for example
`xmlDocument(xml) { "Item" { each { attribute("Name") } } }`.

For HTML destined for an XML 1.0 consumer, adapt character data after HTML tokenization.

```kotlin
import it.skrape.core.htmlDocumentWithXmlCharacters

val paragraph = htmlDocumentWithXmlCharacters("<p title='a&#12;b'>x\uFFFF</p>").findFirst("p")
check(paragraph.attribute("title") == "a b")
check(paragraph.wholeText == "x\uFFFD")
```

The converter replaces form feeds with spaces and other invalid characters with U+FFFD.
It handles text, script and style data, attributes, comments and template content. It separates
consecutive hyphens in comments and adds a space after a final hyphen. Element and attribute
names stay unchanged. Use an XML serializer for output.
