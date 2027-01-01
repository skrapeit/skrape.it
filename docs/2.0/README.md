# Scrape Hacker News with Kotlin

Use a typed extractor to turn repeated elements into a list of Kotlin objects.
A saved input lets you test the mapping before making a request.

**Example.** Read five Hacker News headlines with source names and links.
The [project](quickstart) includes a small sample you can run without visiting the site.
For a smaller program, [extract a single value](first-value.md#in-kotlin).

## Run the JVM quickstart

[Download the project](https://skrape.it/hacker-news.zip) and unzip it, or copy
[settings.gradle.kts](quickstart/settings.gradle.kts), [build.gradle.kts](quickstart/build.gradle.kts)
and [src/main/kotlin/Main.kt](quickstart/src/main/kotlin/Main.kt) into an empty directory.
Use Gradle 9.9.4 and JDK 17. The project uses Kotlin 2.5.0 and Maven Central.

```sh
gradle run --args=sample
gradle run
```

In a checkout of the library, use `./gradlew -p docs/2.0/quickstart run` from the root.
Gradle downloads dependencies on first use. The sample reads local HTML and prints two stories.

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
