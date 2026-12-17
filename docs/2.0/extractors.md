# From HTML to Kotlin objects

For HTML and XML strings alone, use the [standalone parser](../../html-parser/README.md).
It ships the HTML tree builder, XML reader and CSS selectors without HTTP or browser dependencies.
Its Native and WebAssembly variants cover more platforms than the combined scraping library.

A bookshop page lists staff picks alongside other books. We want only the picks, in order, with
each book's own author, tags and absolute link. We'll read the same page twice, once with reusable
extractors and once inline. Both versions return the same immutable `Bookshop`.

Use `2.0.0-rc.2` for all modules in this guide. If you have an earlier version, see
[Switch to extract](migration.md#switch-to-extract) for the new imports.

## Try it locally

Run the [bookshop test](../../html-parser/src/commonTest/kotlin/it/skrape/examples/BookshopTest.kt)
from the repository root. It compares both versions with the expected objects using a local HTML string.

```sh
./gradlew :html-parser:jvmTest --tests 'it.skrape.examples.BookshopTest'
```

Use `skrapeit-html-parser` for HTML and XML strings or `skrapeit` for HTTP as well.
Both expose the parser API in `commonMain`. For Gradle on the JVM, add the following.

```kotlin
repositories {
    mavenCentral()
}

dependencies {
    val skrapeVersion = "2.0.0-rc.2"
    implementation("it.skrape:skrapeit:$skrapeVersion")
}
```

## Start with one field

The selector outside the braces sets the search area. Inside the braces, choose what to read.
`"h1" { text }` reads the first heading. `".tag" { eachText }` reads every tag in order.
An empty selection fails for the heading and produces an empty list for the tags.

```kotlin
import it.skrape.core.htmlDocument

fun main() {
    htmlDocument("""<h1>Paper Moon</h1><i class="tag">Sea</i><i class="tag">Poetry</i>""") {
        println("h1" { text })           // Paper Moon
        println(".tag" { eachText })     // [Sea, Poetry]
        println(".city" { textOrNull })  // null
    }
}
```

## Define the bookshop

Start a fresh Kotlin file with these imports and models. The nullable types describe what can
be missing. An author may have no city, a book may have no byline, and a book with no tags
still has a list. Constructor arguments are checked by Kotlin. There is no need for setters,
placeholder values or a zero-argument constructor.

```kotlin
import it.skrape.core.extract
import it.skrape.core.extractor
import it.skrape.core.htmlDocument
import it.skrape.selects.html5.article
import it.skrape.selects.html5.h1
import it.skrape.selects.html5.h2

data class Author(val name: String, val city: String?)
data class Book(val title: String, val url: String, val author: Author?, val tags: List<String>)
data class Bookshop(val name: String, val picks: List<Book>)
```

Add the page below. The third book deliberately sits outside `#staff-picks`. A global search for
all articles would include it. The base URI lets us resolve relative links in a saved fixture.

```kotlin
val html = """
    <h1>Paper Moon</h1>
    <section id="staff-picks">
      <article class="book" data-id="tides" lang="en">
        <h2><a href="/books/tides">Tides</a></h2>
        <p class="byline">
          <b class="name">Lea Park</b>
          <span class="city">Busan</span>
        </p>
        <span class="tag">Sea</span>
        <span class="tag">Poetry</span>
      </article>
      <article class="book" data-id="atlas" lang="en">
        <h2><a href="/books/atlas">Night Atlas</a></h2>
      </article>
    </section>
    <article class="book" data-id="outside" lang="en"><h2>Outside the picks</h2></article>
""".trimIndent()

val page = htmlDocument(html, baseUri = "https://books.example/")
```

## Compose reusable extractors

An `extractor` describes how to read one value. Defining it does no I/O and performs no selection.
Start at the smallest piece you want to reuse and work outward.

```kotlin
val author = extractor {
    Author(
        name = ".name" { text },
        city = ".city" { textOrNull },
    )
}

val book = extractor {
    Book(
        title = h2 { text },
        url = "h2 a" { absoluteUrl("href") },
        author = ".byline" { findFirstOrNull(author) },
        tags = ".tag" { eachText },
    )
}

val bookshop = extractor {
    Bookshop(
        name = h1 { text },
        picks = "#staff-picks" {
            article(".book[data-id]") { each(book) }
        },
    )
}

fun main() {
    val shop = page.extract(bookshop)
    check(shop.picks.map { it.title } == listOf("Tides", "Night Atlas"))
    check(shop.picks.first().author?.city == "Busan")
    check(shop.picks.last().author == null)
    check(shop.picks.last().tags.isEmpty())
    println(shop)
}
```

- **Author.** `.byline` decides where to look. The author extractor only knows how to read a name
  and an optional city. You can apply it to a contributor card elsewhere.
- **Book.** `findFirstOrNull(author)` skips the extractor when there is no byline. An existing
  byline without a `.name` is malformed and still fails. This makes unexpected markup changes visible.
- **Bookshop.** `"#staff-picks" { article(".book[data-id]") { … } }` builds one selector.
  `each(book)` then starts a separate search inside each matching article. The second book
  cannot inherit the first book's author. Duplicates and document order are preserved.

A named extractor is a Kotlin function with a `DomTreeElement` receiver. For an explicit public
type use `it.skrape.core.Extractor<Book>`. Use an inline `each { … }` block when you need
element-specific properties such as `tagName` or an attribute on the matched element itself.

## Write it all inline

For a single page, keep the full mapping beside the selection. Add this function to the file
with the same imports, models and page. It needs none of the named extractors. The check can
go in `main` if you want to compare the two results.

```kotlin
fun readInline(): Bookshop = page.extract {
    Bookshop(
        name = h1 { text },
        picks = "#staff-picks" {
            article {
                withClass("book")
                withAttribute("data-id")
                each {
                    Book(
                        title = h2 { text },
                        url = "h2 a" { absoluteUrl("href") },
                        author = ".byline" {
                            findFirstOrNull {
                                Author(
                                    name = ".name" { text },
                                    city = ".city" { textOrNull },
                                )
                            }
                        },
                        tags = ".tag" { eachText },
                    )
                }
            }
        },
    )
}

// In main: check(readInline() == page.extract(bookshop))
```

When a block repeats, move its constructor into `extractor { … }` and pass it to the same lookup.
For example, `findFirstOrNull { Author(…) }` becomes `findFirstOrNull(author)`.
You can also keep the surrounding page inline and reuse just `each(book)`.

## Choose a selector style

These four expressions select the same books from this fixture. Use raw CSS to paste a selector
from the browser, a tag when it makes the structure clearer, or `withClass` when the selector
depends on a value supplied by your application.

```kotlin
val picks = page.extract {
    val css = "#staff-picks article.book" { each(book) }
    val nested = "#staff-picks" { article(".book[data-id]") { each(book) } }
    val configured = "#staff-picks" {
        article {
            withClass("book")
            withAttribute("data-id")
            withAttribute("lang", "en")
            each(book)
        }
    }
    val explicit = "#staff-picks article.book" { findAll { map(book) } }
    check(css == nested && nested == configured && configured == explicit)
    css
}
```

Each `withClass` or `withAttribute` adds a requirement to the same selector. Order does
not matter. `withClass("book", "featured")` requires both classes. Pass individual tokens,
including literal punctuation such as `"price.usd"`. A blank token or a space-separated
list in one argument is rejected. `withAttribute("data-id")` checks presence, including
an empty value. `withAttribute("lang", "en")` also checks the value. To make a condition
optional, put `language?.let { withAttribute("lang", it) }` inside the selector.

Nested selector blocks refine the search. They do not automatically select the first parent.
For instance, `"article" { ".tag" { eachText } }` returns one flat list of tags.
`"article" { each { ".tag" { eachText } } }` returns a list per article, including empty lists.
Use the second form whenever the association between a parent and its children matters.

A comma separates alternatives within the same scope. The following selection includes only
featured links and paragraphs inside articles and asides. Matches appear once in document order.

```kotlin
val featured = page.selection("article, aside") {
    "a, p" {
        withClass("featured")
        eachText
    }
}
```

Kotlin 2.5 can bind a link's properties by name, even in reverse declaration order.
For example, inside a block reading a page with at least one link, write
`(val url, val text) = links.first()`. The [consumer test](../../examples/published-kmp/src/commonTest/kotlin/it/skrape/consumer/PublishedLibraryTest.kt)
checks both values on every target.

## Decide what a missing value means

These shortcuts work inside both CSS and HTML tag blocks. The first three rows are intentionally
different for an absent element, an empty element and several matches.

| Inside a selector | No match | One empty element | Several matches |
| --- | --- | --- | --- |
| `text` | `ElementNotFoundException` | `""` | First text |
| `textOrNull` | `null` | `""` | First text |
| `eachText` | `[]` | `[""]` | One string per match |
| `attribute("title")` | `ElementNotFoundException` | `null` if the attribute is absent | First element's attribute |
| `absoluteUrl("href")` | `ElementNotFoundException` | `""` if missing or unresolvable | First element's resolved URL |

`text` uses the normalized text of the first matching subtree. For the combined text of all
matches use `findAll { text }`. For text owned directly by the first node use `findFirst { ownText }`.

An empty attribute such as `title=""` stays `""`. When the element itself is optional, use
`"img" { findFirstOrNull { attribute("alt") } }`. To keep the positions of images without
an alt attribute, use `"img" { each { attribute("alt") } }`. The resulting list includes nulls.

## Choose how many objects to read

Use these expressions inside a selector such as `article(".book[data-id]") { … }`. The same operations
accept a named extractor or an inline block.

| Operation | No match | More than one match | Useful for |
| --- | --- | --- | --- |
| `each(book)` | Empty list | All in document order | Rows and cards |
| `findFirst(book)` / `findLast(book)` | Throws | First / last | A required lead or closing item |
| `findFirstOrNull(book)` / `findLastOrNull(book)` | `null` | First / last | An optional lead or closing item |
| `findSingle(book)` | Throws | Throws | A unique item where duplicates indicate a page change |
| `findSingleOrNull(book)` | `null` | `null` | Use a value only when unambiguous |
| `findByIndex(1, book)` | Throws | Second, or throws if missing | A required position, counted from zero |
| `findByIndexOrNull(1, book)` | `null` | Second, or `null` if missing | An optional position |

Required misses throw `ElementNotFoundException`. Several matches for `findSingle` throw
`IllegalArgumentException`. A malformed selector still throws `InvalidSelectorException`.
Optional lookups skip the block on a miss. Exceptions from a block, including a failed conversion
or a missing required field inside an existing object, propagate.

`each` returns a list of projected values. `findAll` passes the complete list of elements to its
block, even when empty. Use it to inspect the count, take a subset before mapping or combine rows.

```kotlin
val firstTen = page.extract {
    "#staff-picks article.book" { findAll { take(10).map(book) } }
}
val poetry = picks.filter { "Poetry" in it.tags }.sortedBy { it.title }
```

## Reuse the same mapping

An extractor is independent of the source of the HTML. Apply it to a parsed document, an
individual element, a second layout or a browser snapshot's HTML. Keep the document around
when reading several views of the same page.

```kotlin
val firstCard = page.findFirst("#staff-picks article")
val firstBook = firstCard.extract(book)
val anotherLayout = htmlDocument("""<main><article><h2><a href="/new">New</a></h2></article></main>""",
    baseUri = "https://books.example/",
) {
    "main article" { each(book) }
}
```

A named extractor can also read XML. Import `it.skrape.core.xmlDocument` and use the exact
attribute case, for example `xmlDocument(xml) { "Item" { each { attribute("Name") } } }`.
Inline `page.extract { titleText }` retains the specific `Doc` receiver, and
`firstCard.extract { tagName }` retains `DocElement`.

## Adapt HTML characters for XML

Use `htmlDocumentWithXmlCharacters` when an XML 1.0 consumer cannot accept the original
character data. Parse first so HTML tokenization and element placement stay unchanged.

```kotlin
import it.skrape.core.htmlDocumentWithXmlCharacters

val doc = htmlDocumentWithXmlCharacters("<p title='a&#12;b'>x\uFFFF</p>")
val paragraph = doc.findFirst("p")
check(paragraph.attribute("title") == "a b")
check(paragraph.wholeText == "x\uFFFD")
```

The converter handles text, script and style data, comments and attribute values,
including template content. It replaces form feeds with spaces and other characters
outside the XML 1.0 character set with U+FFFD. In comments it separates consecutive
hyphens and adds a space after a final hyphen. Element and attribute names stay
unchanged. You still need an XML serializer for XML output. Use `htmlDocument`
for unchanged HTML characters or `xmlDocument` to parse XML input.

## Add fallbacks and conversions

Use normal Kotlin expressions on the extracted values. The code below reads a second selector
only if the first is absent. Use `takeIf` as well if a blank heading should trigger the fallback.

```kotlin
val label = page.extract {
    ".short-title" { textOrNull }?.takeIf { it.isNotBlank() } ?: h1 { text }
}
val copies = htmlDocument("""<span class="stock">12</span>""") {
    ".stock" { text.toInt() }
}
```

`text.toInt()` rejects malformed numbers. Use `textOrNull?.toIntOrNull()` if you deliberately
want missing and malformed numbers to share the same fallback. Keep amounts in an appropriate
domain type and handle the source's currency and locale explicitly.

## Fetch a page

Use the main `skrapeit` artifact and add the following imports at the top of the file.
The two `extract` imports target different receivers. The core one reads a parsed tree.
The fetcher one reads the HTML of a response.

Each access to `response.document` parses the body again. To read several fields from the same
page, group them in one `extract { ... }` block or store the document in a local `val`.

```kotlin
import it.skrape.fetcher.extract
import it.skrape.fetcher.response
import it.skrape.fetcher.skrape
```

For a simple GET, use `skrape(pageUrl, bookshop)`. For a one-off result, pass an inline block.
Both functions suspend. Relative links resolve against the final URL after redirects.

```kotlin
suspend fun fetchShop(pageUrl: String): Bookshop = skrape(pageUrl, bookshop)

suspend fun pickTitles(pageUrl: String): List<String> = skrape(pageUrl) {
    "#staff-picks" { article(".book") { h2 { eachText } } }
}
```

To send headers, change the request or check the status before parsing, use the full HTTP DSL.
An HTTP error status is still a response. These blocks share one request, including with a custom
`skrape(fetcher)`. Each HTML projection parses the body, so group related fields in a single mapping.

```kotlin
suspend fun fetchChecked(pageUrl: String): Bookshop = skrape {
    request {
        url = pageUrl
        headers { "Accept-Language" to "en" }
    }
    response { check(status.code == 200) }
    extract(bookshop)
}
```

`extract { h1 { text } }` also works inline. Use `response { … }` to combine status, headers
and parsed fields in one object. If a builder is required, create it inside `response` and
return it with `MyBuilder().also { builder -> … }`. The [HTTP guide](../../README.md#fetch-and-extract)
covers response sharing, timeouts and explicit retries.

## Render a page

With JavaScript, the source of the HTML changes. Keep `bookshop`, `book` and `author`.
Add the `skrapeit-browser` module at the same version, or a backend such as
`skrapeit-browser-htmlunit` on the JVM. Add the imports alongside the HTTP imports.
Kotlin picks the matching `skrape` and `extract` by receiver and argument type.

```kotlin
import it.skrape.browser.BrowserBackend
import it.skrape.browser.extract
import it.skrape.browser.skrape

suspend fun renderShop(browser: BrowserBackend, pageUrl: String): Bookshop = skrape(browser) {
    request {
        url = pageUrl
        actions { waitFor("#staff-picks article.book") }
    }
    response { check(url.isNotBlank()) }
    extract(bookshop)
}
```

Choose a backend that supports `waitFor`. For a single field use `extract { h1 { text } }`.
The extractor resolves links against the final URL and works without HTTP metadata.
For the final URL, raw HTML or optional navigation status use `response { url }`,
`response { html }` or `response { navigation?.status }`.

The first read renders the page once. Additional reads share the same snapshot, including
concurrent readers. A failed selector does not invalidate the snapshot. A failed or cancelled
render is remembered too. Call `render()` only when you intend to run every action again.
If the request needs to change, start a new `skrape` block.

The [browser consumer test](../../examples/published-kmp/src/commonTest/kotlin/it/skrape/consumer/PublishedRemoteTest.kt)
checks the render count and runs the same API with a remote backend.

## Turn the result into JSON

Serialization is optional. For [kotlinx.serialization](https://kotlinlang.org/docs/serialization-get-started.html),
apply the Kotlin serialization plugin with the same version as your Kotlin compiler. Add the JSON
library to the application, using `commonMain.dependencies` for shared code. Here are the additions
for the Kotlin/JVM versions used by this project.

```kotlin
plugins {
    kotlin("plugin.serialization") version "2.5.0"
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
}
```

Import `kotlinx.serialization.Serializable` and `kotlinx.serialization.json.Json`. Add
`@Serializable` to **all three** classes, including `Author` and `Book`. Replace the previous
`main` with this one. The selectors stay the same.

```kotlin
val pretty = Json { prettyPrint = true }

fun main() {
    val shop = page.extract(bookshop)
    println(pretty.encodeToString(shop))
}
```

The second book has no author or tags. The difference between a missing object and an empty
collection survives serialization.

```json
{
    "name": "Paper Moon",
    "picks": [
        {
            "title": "Tides",
            "url": "https://books.example/books/tides",
            "author": {
                "name": "Lea Park",
                "city": "Busan"
            },
            "tags": [
                "Sea",
                "Poetry"
            ]
        },
        {
            "title": "Night Atlas",
            "url": "https://books.example/books/atlas",
            "author": null,
            "tags": []
        }
    ]
}
```
