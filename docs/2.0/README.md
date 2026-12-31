# Scrape Hacker News with Kotlin

[Choose a client](clients.md) · [Native CLI](../cli/first-job.md) · [MCP for agents](../cli/local-mcp.md)

Get five headlines, their source sites and links in a single request. The [example project](quickstart)
uses **2.0.0-rc.3**. It also runs against saved HTML so you can change selectors without
repeatedly contacting the site.

The HTTP client loads the page. The parser builds the DOM. Your extractor turns each result
into a Kotlin object. When a site needs JavaScript, [skrape{it} Browser](../../browser/dom/README.md)
can run the scripts before the same extractor reads the page.

[All packages and targets](install.md) · [Extractor guide](extractors.md) · [Migration](migration.md) · [1.x archive](https://github.com/skrapeit/skrapeit-docs)

New to this? A selector picks the links you care about. An extractor turns each match
into a value. [Learn the basics](basics.md) or [choose another recipe](recipes.md).

## Run the JVM quickstart

[Download the project](https://skrape.it/hacker-news.zip) and unzip it, or copy
[settings.gradle.kts](quickstart/settings.gradle.kts), [build.gradle.kts](quickstart/build.gradle.kts)
and [src/main/kotlin/Main.kt](quickstart/src/main/kotlin/Main.kt) into an empty directory.
Use Gradle 9.9.4 and JDK 17. The project uses Kotlin 2.5.0 and Maven Central.

```sh
gradle run
gradle run --args=sample
```

For a candidate awaiting publication, [use the staged repository](install.md#test-a-local-candidate).
In a checkout of the library, use `./gradlew -p docs/2.0/quickstart run` from the root.
The first run downloads dependencies. The sample then works offline and prints these two stories.

```text
Kotlin (kotlinlang.org)
https://kotlinlang.org/
Ask HN: What are you building? (HN)
https://news.ycombinator.com/item?id=42
```

The live run prints five stories as soon as the response arrives. The default HTTP client
lets the JVM exit as soon as the application finishes.
Use `--args=sample` for quick iterations on your selectors.

## How it works

```kotlin
val story = extractor {
    Story(
        title = a { text },
        url = a { absoluteUrl("href") },
        site = ".sitestr" { textOrNull },
    )
}

val frontPage = extractor { ".titleline" { each(story) } }
```

The first anchor opens the story. A discussion can have a relative link and no external site.
`each(story)` keeps the three fields together. [See the input HTML and Kotlin types](extractors.md).

| Where the data lives | How to read it |
| --- | --- |
| Saved HTML | [`htmlDocument(html, baseUri).extract(frontPage)`](parse.md) |
| The HTTP response | [`skrape(url, frontPage)`](fetch.md) |
| The page after a click | [`skrape(browser) { … }` and `extract(frontPage)`](browser.md) |
| Your own transport or browser | [Implement `Fetcher<T>` or `BrowserBackend`](custom.md) |
| A browser running on another machine | [Remote rendering](../../browser/remote/README.md) returns HTML for local extraction |

For a [local publication](../../examples/README.md#test-a-local-publication), pass
`-PskrapeitRepository=/absolute/path/to/repo -PskrapeitVersion=2.0.0-rc.3` to Gradle.
CI supplies a loopback URL as the argument to test HTTP extraction without external traffic.
