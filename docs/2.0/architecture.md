# How skrape{it} works

A cinema app needs the times with seats left. You might start with a saved listing,
fetch the current page or click through to tomorrow’s schedule. **How you get
the page** and **what you read from it** are separate decisions.

[Start with the cinema example](basics.md) · [Choose a package](install.md#packages-and-targets) · [Browse recipes](recipes.md)

## From a page to Kotlin

> **Follow the data through your app**
>
> 1. [Saved HTML](parse.md) [HTTP request](fetch.md) [Browser actions](browser.md)
> 2. [HTML parser](../../html-parser/README.md)
> 3. [Selectors and extractors](extractors.md)
> 4. [Kotlin objects](recipes/jobs.md) [Test assertions](testing.md)

Choose **one** way into the first step. The [parser](../../html-parser/README.md) builds a
tree from HTML or XML. A selector locates the interesting parts. An extractor describes
how to turn those parts into a value, such as a list of times or a job with a title and location.

If you have used a JSON library, think of this as deserializing a web page. You provide
the mapping between the page and the fields of your Kotlin object.

```kotlin
import it.skrape.core.extract
import it.skrape.core.extractor
import it.skrape.core.htmlDocument
import it.skrape.fetcher.skrape
import it.skrape.selects.html5.time

val available = extractor { "#shows li:not(.sold-out)" { time { eachText } } }

fun fromFile(html: String) = htmlDocument(html).extract(available)
suspend fun fromWebsite(url: String) = skrape(url, available)
```

Run the first function on a saved listing in a test. Use the second when the website
sends the times in its initial response. If the page needs a click, [pass the mapping
to the browser](recipes/javascript.md) after the interaction.

## Choose the lightest way to get the page

| What you can see | Start with | What you gain |
| --- | --- | --- |
| An HTML string, XML feed or test response | [Standalone parser](../../html-parser/README.md) | Read it offline, with only Kotlin and our DSL at runtime |
| The data in the downloaded page | [HTTP](fetch.md) | Fetch and extract in one call |
| The data after a click, a form or a script | [skrape{it} Browser](../../browser/dom/README.md) | A local headless browser in one dependency |
| A page that depends on precise layout or graphics | [Chromium](browser.md#when-to-use-chromium) | Use Playwright or direct CDP through the same action API |
| A mobile app with a device browser | [Mobile WebViews](../../browser/webview/README.md) | Render on the phone |
| A client that needs a browser on another machine | [Remote](../../browser/remote/README.md) | Send actions to your own server or Cloud and extract locally |

## What comes with skrape{it} Browser?

The [JVM package](../../browser/dom/README.md#supported-hosts) contains the browser itself.
You can develop the cinema scraper on an Apple Silicon Mac and deploy the same app to
a supported Linux server. Neither machine needs Chromium, a browser driver or a browser
download on first run.

> **What happens when you click Tomorrow**
>
> 1. [Your Kotlin code requests the listing](recipes/javascript.md)
> 2. [A local browser process runs the script and clicks the button](../../browser/dom/reference.md#how-a-document-runs)
> 3. [Your Kotlin code reads the updated HTML](extractors.md)

The library starts the matching executable in isolation for each document. To move this
work off the device, a [remote backend](../../browser/remote/README.md) lets an app send
the actions to a server and receive the page back.
The [platform guide](https://docs.skrape.it/platforms) shows where each option runs.

## What Kotlin Multiplatform buys you

Your Android and iPhone apps both need to know which screenings are sold out.
Kotlin Multiplatform lets you compile the same Kotlin code for several platforms.
Put the extraction rules, data classes and tests in the shared part of the project.

> **One rule for every screen**
>
> 1. [Shared Kotlin code](recipes/mobile.md)
> 2. [JVM backend](fetch.md) [Android app](../../browser/webview/README.md) [iPhone app](../../browser/webview/README.md) [Web app](https://docs.skrape.it/platforms)

When the cinema changes how it marks sold-out shows, fix one extractor and run its tests.
Each app can keep its own user interface. Rebuild and ship each consumer to deliver the fix.
If all your clients need exactly the same data, fetching it once on a server can save repeated work.

## Where Cloud fits

Run the open-source library on your own machine without an account. When you need a
hosted service, decide what you want to get back.

- **Rendered HTML**. [Remote rendering](https://docs.skrape.it/cloud#render-with-kotlin) runs browser actions for a trusted client. Your code extracts the fields.
- **Fresh rows**. [The extraction API](https://docs.skrape.it/cloud#extract-rows) runs the job on demand and returns structured data.
- **A reusable result**. [Scheduled feeds](https://docs.skrape.it/feeds) refresh independently of the applications reading them.

> **One refresh, many readers**
>
> 1. [Website](https://docs.skrape.it/cloud#pick-css-selectors-visually)
> 2. [Scheduled Cloud extraction](https://docs.skrape.it/feeds)
> 3. [Last successful result](https://docs.skrape.it/feeds#recover-from-a-page-change)
> 4. [JSON API](recipes/feedapi.md) [AI assistant via MCP](recipes/aidata.md)

A read uses the saved result. Check its timestamp and freshness before using it for
time-sensitive decisions. Keep credentials on a trusted server.

## If you already use other tools

| Familiar task | Where it fits in skrape{it} |
| --- | --- |
| Inspect an HTTP response with curl or Postman | Start with [requests and responses](fetch.md). Check status, headers and the page in one Kotlin block. |
| Pick elements with jsoup, Beautiful Soup or CSS | [Parse HTML](parse.md), scope a selector to one row and map each match to a Kotlin value. |
| Map JSON to objects with Jackson or kotlinx.serialization | Write an [extractor](extractors.md) for the corresponding fields in HTML. |
| Drive a page with Playwright or Selenium | Share [browser actions](browser.md) and plug in an engine. Keep [Playwright](../../browser/playwright/README.md) for Chromium workflows. |
| Assert a response in a Spring or Ktor test | Add [HTML assertions](recipes/webtests.md) alongside the status check. |
| Connect a dashboard or an n8n workflow to an API | Give it the [JSON endpoint](recipes/feedapi.md) of a scheduled extraction. |

## Bring your own pieces

Keep your configured Ktor client, implement `Fetcher<T>` to read from a cache or supply a
`BrowserBackend` to connect another renderer. An extractor or selector extension can live in
your own Kotlin module. [Build an extension](custom.md) or [compare the published packages](install.md).
