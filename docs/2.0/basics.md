# What is web scraping?

You want to take a friend to the cinema tomorrow. You open the film page, click
**Tomorrow** and send your friend the times that still have seats.

| Showing | Availability | What you send |
| --- | --- | --- |
| 18:30 | Seats available | 18:30 |
| 21:00 | Sold out | — |

Now imagine doing that for every cinema in town, every day. **Web scraping** is the
part where software reads the page and picks out the information you would copy by hand.
Your app can use the result to build a calendar, compare prices or send a notification.

If the cinema offers an API, a way for programs to request its schedule directly,
start there. When the listing only exists on a page, skrape{it} can read it.
Check that you can use the source and keep requests to a minimum. A saved page is ideal for practice.

## What does a program see?

HTML is the text that describes a page. A simplified cinema listing might look like this.

```html
<ul id="shows">
  <li><time>18:30</time> Seats available</li>
  <li class="sold-out"><time>21:00</time> Sold out</li>
</ul>
```

A **parser** turns that text into a tree of elements. Both times belong to the same list.
One has a parent marked `sold-out`. A **selector** is a rule that picks elements from the tree.
The same CSS selectors you use to style a page can help you read it.

| Selector | What it means | Result |
| --- | --- | --- |
| `time` | All times on the page | 18:30, 21:00 |
| `#shows time` | Times in the film listing | 18:30, 21:00 |
| `#shows li:not(.sold-out) time` | Times in rows with seats left | 18:30 |

## Read your first page

Run this in place of `Main.kt` in the [JVM quickstart](README.md).
The [standalone parser](../../html-parser/README.md) is enough for this example.

```kotlin
import it.skrape.core.htmlDocument
import it.skrape.selects.html5.time

fun main() {
    val html = """
        <ul id="shows">
          <li><time>18:30</time> Seats available</li>
          <li class="sold-out"><time>21:00</time> Sold out</li>
        </ul>
    """.trimIndent()

    val available = htmlDocument(html) {
        "#shows li:not(.sold-out)" { time { eachText } }
    }
    println(available) // [18:30]
}
```

The nested braces read from the outside in. Pick the available rows, look for a time
inside them, then collect each time as text. This way of writing familiar Kotlin to describe
a particular task is called a **domain-specific language**, or DSL.

## When the page changes after a click

An HTTP request gets the page the server sends. Sometimes that only includes today's shows.
JavaScript runs in the browser and replaces them when you click **Tomorrow**.
A **headless browser** can do that without opening a visible window.

[skrape{it} Browser](../../browser/dom/README.md) comes with its own renderer.
On a supported Linux server or Apple Silicon Mac, add the browser package to your
Kotlin/JVM project and run it. There’s no browser to install or service to start.

[Try the click with skrape{it} Browser](recipes/javascript.md). The selector stays the same.
If the cinema changes its markup, update your rule and check it against [a saved page in a test](recipes/webtests.md).

## Where to go next

- [Try a real website](README.md) and turn the Hacker News front page into a reading list.
- [Explore the architecture](architecture.md) to choose between a saved page, an HTTP request and a browser.
- [Browse the recipes](recipes.md) for projects you can build with the result.
