# Extract one value

Start with a short piece of HTML you control. Choose **one** of the paths
below. You can run the Kotlin or terminal example without a live website.

## Example input

```html
<article><h1>First light</h1></article>
```

The CSS selector `article h1` means “a level-one heading inside an article”.
The rule requires exactly one match. The text we expect is **First light**.

## In a terminal

[Install the CLI](../cli/first-job.md#install), then paste this into a shell.

```sh
printf '%s' '<article><h1>First light</h1></article>' | skrape extract - --css 'article h1' --one
```

The dash tells skrape to read from the pipe. Look for `{"value":"First light"}`
in `results[0].rows`. The rest of the report describes what matched.
[Read a URL next](../cli/first-job.md#extract-a-value).

## In Kotlin

[Add the library](install.md#gradle) to a JVM project. Alternatively, unzip
the [starter project](https://skrape.it/hacker-news.zip), replace
`src/main/kotlin/Main.kt` with this program and run `gradle run`.

```kotlin
import it.skrape.core.htmlDocument

fun main() {
    val title = htmlDocument("<article><h1>First light</h1></article>") {
        findSingle("article h1") { text }
    }
    println(title) // First light
}
```

`htmlDocument` reads the markup. Inside the block, `findSingle` selects the
heading, and `text` returns its content as a Kotlin string.
[Read a list next](dsl.md#read-the-expression-from-the-inside-out).

## With an AI assistant

If the assistant can run shell commands, it can use the same CLI command.
For a dedicated tool, [install the CLI](../cli/first-job.md#install) and save
the input as `article.html`. In a client that accepts `mcpServers`, add this
entry to your existing configuration. Replace the path with the absolute path
to your file and restart the connection.

```json
{
  "mcpServers": {
    "skrape": {
      "command": "skrape",
      "args": ["mcp", "--document", "article=/absolute/path/to/article.html"]
    }
  }
}
```

**Example request**

> Use skrape on the document named article. Extract the text of exactly one
> `article h1`. Show the selector and the number of matches.

Check that the tool reports one match. The assistant should return **First light**.
[See how access works](../cli/local-mcp.md).

## Test the assumption

Insert `<h1>Second light</h1>` before `</article>` and run the same rule again.
The CLI reports a failure and Kotlin throws because two headings match.
If two are valid, [collect all matches](dsl.md#choose-a-match-count-deliberately).
If one is required, narrow the selector or fix the input.

[Try complete recipes](recipes.md) · [Compare the three interfaces on one offer](clients.md)
