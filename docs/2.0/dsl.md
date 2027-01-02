# Kotlin DSL

The DSL lets you select part of a page and return a Kotlin value in the
same block. Start with [one heading](first-value.md#in-kotlin). Here you’ll
collect a list, handle missing fields and reuse the rule on another page.

**Running example.** An index contains two articles and a footer. We want
the two article titles. The footer link should stay out of the result.

Use [`skrapeit-html-parser`](install.md) for the document DSL. The main
`skrapeit` dependency includes it and adds HTTP and assertions. You can paste
the Kotlin blocks below, in order, into `Main.kt` in the [JVM project](README.md).
The final `main` checks the results without making a network request.

## Read the expression from the inside out

```kotlin
import it.skrape.core.extract
import it.skrape.core.extractor
import it.skrape.core.htmlDocument
import it.skrape.fetcher.skrape
import it.skrape.selects.CssSelectable
import it.skrape.selects.DocElement
import it.skrape.selects.html5.a
import it.skrape.selects.html5.article
import it.skrape.selects.html5.h2

val page = htmlDocument(
    """
    <main id="index">
      <article class="entry pinned" data-id="a">
        <h2><a href="a">Alpha</a></h2>
        <span class="by">Ada</span>
      </article>
      <article class="entry" data-id="b">
        <h2><a href="b">Beta</a></h2>
      </article>
    </main>
    <footer><a href="/about">About</a></footer>
    """.trimIndent(),
    baseUri = "https://example.org/items/",
)

val titles = page.extract { "article h2 a" { eachText } }
```

The result is `listOf("Alpha", "Beta")`. `eachText` yields a `List<String>`. The selector block returns that list, and
`extract` passes it to `titles`. No output variable or mutable builder is needed.
If you only read the document once, use `htmlDocument(markup) { … }` directly.

| Inside | Receiver | Typical operation |
| --- | --- | --- |
| `page.extract { … }` | The parsed document | Start at the document root |
| `article { … }` or `".entry" { … }` | `CssSelector` | Refine a query or ask for matches |
| `each { … }` or `findSingle { … }` | One `DocElement` | Read attributes and children from that element |
| `findAll { … }` | `List<DocElement>` | Use Kotlin collection operations on the matches |

## Choose a selector style

These expressions return the same two strings. Use the spelling that makes the
important constraint easiest to see.

```kotlin
val byCss = page.extract { "article.entry h2 a" { eachText } }
val byTag = page.extract { article(".entry") { h2 { a { eachText } } } }
val byFilter = page.extract {
    article {
        withClass("entry")
        h2 { a { eachText } }
    }
}
val byFunction = page.selection("article.entry h2 a") { eachText }
val firstTitle = (page findFirst "article h2 a").text
```

- A CSS string followed by braces calls `String.invoke` in a selectable scope.
  `selection(css) { … }` is its explicit form. Both also accept a variable.
- Tag functions are extensions from `it.skrape.selects.html5`. The argument is a
  **suffix**. `article(".entry")` means `article.entry`. A nested `".entry"`
  searches descendants instead. Use CSS for a direct child (`>`) or a sibling (`+`).
- `findFirst` and `findAll` accept infix notation when you pass only CSS. The
  parenthesized expression above returns an element before `.text` runs.
- Nested selectors operate on the whole selection. `each` changes the scope
  to one matching element at a time. Even comma-separated alternatives stay
  inside the outer scope.

## Add conditions without building CSS strings

```kotlin
fun pinned(id: String) = page.extract {
    "main" {
        withId = "index"
        article {
            withClass("entry", "pinned")
            withAttribute("data-id", id)
            findSingleOrNull { h2 { text } }
        }
    }
}
```

Set filters before reading a value. Both class tokens must be present. Pass
each token separately. `withAttribute("data-id")` checks presence, including
an empty attribute. The two-argument form compares the literal value with case
sensitivity. Raw CSS attribute equality can ignore case. Prefer the filter for
an exact identifier, including identifiers with quotes or spaces.

## Choose a match count deliberately

| Expression in a selector block | No matches | One match | More than one |
| --- | --- | --- | --- |
| `text` | Throws | Text | First text |
| `textOrNull` | `null` | Text | First text |
| `eachText` | Empty list | List of one | All texts in order |
| `findSingle { text }` | Throws | Text | Throws |
| `findSingleOrNull { text }` | `null` | Text | `null` |
| `each { … }` | Empty list | List of one | One mapped value per match |

Use `findSingle` if duplicates indicate a broken rule. `findSingleOrNull`
cannot distinguish absence from ambiguity. `findFirstOrNull` skips its block
on a miss. A malformed selector or a failure inside the block still propagates.
For indexed access, `findByIndexOrNull(1)` reads the second match if present.

```kotlin
val second = page.extract { article { findByIndexOrNull(1) { attribute("data-id") } } }
val firstTwo = page.extract { article { findAll { take(2).map { it.text } } } }
val empty = htmlDocument("<p title=''></p>") {
    Triple("p" { textOrNull }, "p" { attribute("title") }, ".by" { textOrNull })
}
```

`empty` contains `""`, `""` and `null`. A missing attribute also gives `null`,
but `attribute` on a selector still requires an element. If both are optional,
use `findFirstOrNull("img") { attribute("alt") }`. Use `?.takeIf { it.isNotBlank() }`
before a fallback only if a blank value means the same thing as a missing one.

## Keep related fields together

```kotlin
data class Entry(val id: String, val title: String, val url: String, val author: String?)

val entry: DocElement.() -> Entry = {
    val id = requireNotNull(attribute("data-id"))
    val author = ".by" { textOrNull }
    findSingle("h2 a[href]") {
        Entry(id, text, absoluteUrl("href"), author)
    }
}

val entries = extractor { article(".entry") { each(entry) } }
val rows = page.extract(entries)
val featured = page.extract { article(".pinned") { findSingle(entry) } }
```

The row mapping uses a `DocElement` receiver because it reads the row’s own
`data-id`. A general `extractor` also accepts a document, so its receiver
only exposes operations shared by a document and an element.

Read the optional byline **inside each row**. Two separate lists of titles
and authors would lose their alignment as soon as one byline was missing.
The inner `findSingle` changes the receiver to the anchor. Capturing `id` and
`author` first makes their source clear. The DSL marker restricts accidental
access to outer receivers.

`text` combines normalized text from an element and its descendants. Use
`ownText` on an element for its direct text, `html` for its contents or
`outerHtml` to include the tag. `attribute("href")` keeps the original value.
`absoluteUrl("href")` resolves it against the base URI and returns an empty
string if resolution fails. Check it before relying on a required URL.

## Reuse a rule across inputs

```kotlin
fun CssSelectable.entryTitles() = "article.entry h2 a" { eachText }

suspend fun fromHttp(url: String): List<Entry> = skrape(url, entries)

fun main() {
    check(titles == listOf("Alpha", "Beta"))
    check(listOf(byCss, byTag, byFilter, byFunction, page.entryTitles()).all { it == titles })
    check(firstTitle == "Alpha" && second == "b" && firstTwo.size == 2)
    check(pinned("a") == "Alpha" && pinned("A") == null)
    check(empty == Triple("", "", null))
    check(rows == listOf(
        Entry("a", "Alpha", "https://example.org/items/a", "Ada"),
        Entry("b", "Beta", "https://example.org/items/b", null),
    ))
    check(featured == rows.first())
}
```

Use a `CssSelectable` extension for a recurring query. Use `extractor { … }`
for a mapping that can run on a document or a selected element. Defining it
performs no I/O. `page.extract(entries)` works on the parsed tree. Calling
`fromHttp(url)` makes a request. For a rendered page, pass the browser snapshot
to [the same extractor](extractors.md#render-a-page).

## Continue with a specific task

- [HTTP requests and responses](fetch.md) covers configuration and the HTTP `extract` import.
- [Parsing and assertions](parse.md) covers XML, links, images and infix matchers.
- [Extractors](extractors.md) covers nested models, JSON-LD, tables and serialization.
- [Extend the DSL](custom.md) shows where to add a domain-specific helper.
- [Recipes](recipes.md) collects runnable applications and test cases.
