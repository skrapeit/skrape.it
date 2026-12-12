<img width="150px" height="150px" align="right" src="skrape.png"/>

[![Documentation](https://img.shields.io/badge/skrape%7Bit%7D-docs-blue.svg)](https://docs.skrape.it)
[![maven central](https://img.shields.io/maven-central/v/it.skrape/skrapeit.svg?color=0)](https://search.maven.org/search?q=g:it.skrape%20AND%20a:skrapeit&skrapeit=gav)
[![skrape-it @ kotlinlang.slack.com](https://img.shields.io/static/v1?label=kotlinlang&message=skrape-it&color=blue&logo=slack)](https://kotlinlang.slack.com/archives/CSPDWD4R4)
[![License](https://img.shields.io/github/license/skrapeit/skrape.it.svg)](https://github.com/skrapeit/skrape.it/blob/master/LICENSE)

[![master build status](https://github.com/skrapeit/skrape.it/actions/workflows/build.yml/badge.svg)](https://github.com/skrapeit/skrape.it/actions)
![last commit](https://img.shields.io/github/last-commit/skrapeit/skrape.it)
[![Codecov](https://img.shields.io/codecov/c/github/skrapeit/skrape.it.svg)](https://codecov.io/gh/skrapeit/skrape.it)
[![JDK](https://img.shields.io/badge/jdk-17-green.svg)](#)

[![contributions welcome](https://img.shields.io/badge/contributions-welcome-brightgreen.svg?style=flat)](https://github.com/skrapeit/skrape.it/issues)
[![GitHub contributors](https://img.shields.io/github/contributors/skrapeit/skrape.it)](https://github.com/skrapeit/skrape.it/graphs/contributors)
[![Donate](https://img.shields.io/badge/-donate-blue.svg?logo=paypal)](https://www.paypal.me/skrapeit)
[![Awesome Kotlin Badge](https://kotlin.link/awesome-kotlin.svg)](https://kotlin.link/?q=Testing)

# skrape{it}

skrape{it} is a Kotlin Multiplatform library for testing and extracting data from HTML and XML.
The shared API offers CSS selectors, a Kotlin DSL, assertions and suspending HTTP requests.

The 2.0.0 line targets JVM 17+, Android API 26+, iOS devices and Apple Silicon simulators, and
Kotlin/JS on Node.js and in browsers. In a browser, HTTP requests follow the host's CORS and
header and cookie rules. JavaScript rendering is available separately on JVM through HtmlUnit.
See the [2.0.0 target matrix](docs/decisions/0001-kmp-first-release.md).

## Installation

The examples below use the planned stable version `2.0.0`. Use the version you are testing for
a prerelease or a snapshot.

In a Kotlin Multiplatform Gradle project, add the dependency to `commonMain`. For a JVM or
Android Gradle project, use the same coordinate in the usual dependencies block.

```kotlin
kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation("it.skrape:skrapeit:2.0.0")
        }
    }
}
```

With Maven, use the JVM artifact.

```xml
<dependency>
    <groupId>it.skrape</groupId>
    <artifactId>skrapeit-jvm</artifactId>
    <version>2.0.0</version>
</dependency>
```

Releases are distributed via Maven Central. For development snapshots, also add
`https://central.sonatype.com/repository/maven-snapshots/` and use the version from the
[latest successful snapshot job](https://github.com/skrapeit/skrape.it/actions/workflows/build.yml).
To build against a local publication, see the [consumer examples](examples).

## Parse and assert

```kotlin
import it.skrape.core.htmlDocument
import it.skrape.matchers.toBe

val link = htmlDocument(
    """<article><a href="/news">Read more</a></article>""",
    baseUri = "https://example.org/",
) {
    "article a" {
        findFirst {
            text toBe "Read more"
            absoluteUrl("href")
        }
    }
}
```

`htmlDocument` takes a decoded string. For XML, use
`xmlDocument("<Feed><Item /></Feed>")` from `it.skrape.core` to apply XML parsing rules.
Use your platform's I/O to read and decode files or streams before parsing.

## Fetch and extract

```kotlin
import it.skrape.core.htmlDocument
import it.skrape.fetcher.AsyncFetcher
import it.skrape.fetcher.extractIt
import it.skrape.fetcher.response
import it.skrape.fetcher.skrape
import it.skrape.matchers.toBe

suspend fun fetchTitle(pageUrl: String): String = skrape(AsyncFetcher) {
    request { url = pageUrl }
    response {
        status { code toBe 200 }
        htmlDocument { titleText }
    }
}

data class Article(var title: String = "")

suspend fun fetchArticle(pageUrl: String): Article = skrape(AsyncFetcher) {
    request { url = pageUrl }
    extractIt({ Article() }) { article ->
        article.title = htmlDocument { titleText }
    }
}
```

`AsyncFetcher` selects the default Ktor engine for the current target. If you already manage a
Ktor client, pass it to `AsyncFetcher.withClient(client)` and close it when your application
is done with it. Set proxies, TLS, redirects and timeout support in the supplied client. For
example, install Ktor's `HttpTimeout` plugin to enable request timeouts.

The default `AsyncFetcher` uses the final response URL as the base for relative links, including
on Node and in browsers. With `followRedirects = false`, Node exposes the redirect status and
`Location`, while browser Fetch produces status `0` with empty headers and body. A client
supplied through `withClient` uses the response URL reported by that client. [Ktor JavaScript
engine](https://ktor.io/docs/client-engines.html#js) · [Fetch redirect behavior](https://developer.mozilla.org/en-US/docs/Web/API/Response/type)

`Result.headers` maps each header name to a list of values. Use `httpHeaderValues(name)` to
look up all available values case-insensitively or `httpHeader(name)` for the first value.
Fetch can combine repeated headers into a single comma-separated value. Browsers also hide
`Set-Cookie` from JavaScript. [Fetch response headers](https://developer.mozilla.org/en-US/docs/Web/API/Headers/getSetCookie)

Set request data inside the `request` block:

```kotlin
import it.skrape.fetcher.AsyncFetcher
import it.skrape.fetcher.Method
import it.skrape.fetcher.response
import it.skrape.fetcher.skrape

suspend fun submit(pageUrl: String): Int = skrape(AsyncFetcher) {
    request {
        url = pageUrl
        method = Method.POST
        body { json("""{"name":"Kotlin"}""") }
    }
    response { responseStatus.code }
}
```

## Render JavaScript on JVM

Add `it.skrape:skrapeit-browser-fetcher:2.0.0` alongside the main library to use the optional
HtmlUnit backend on Java 17 or newer. It executes JavaScript within HtmlUnit's supported browser
features. For HTML fetched from a URL, skrape.it waits for background JavaScript after navigation,
up to the request timeout. For inline HTML, it waits up to five seconds before capturing the DOM.
The [headless rendering research](docs/decisions/0002-headless-rendering.md) tracks a separate
real-browser backend.

```kotlin
import it.skrape.core.htmlDocument
import it.skrape.fetcher.BrowserFetcher
import it.skrape.fetcher.response
import it.skrape.fetcher.skrape

suspend fun renderedTitle(pageUrl: String): String = skrape(BrowserFetcher) {
    request { url = pageUrl }
    response { htmlDocument { titleText } }
}

val renderedHtml = BrowserFetcher.render(
    "<title>Before</title><script>document.title = 'After'</script>",
)
val renderedTitle = htmlDocument(renderedHtml) { titleText }
```

## JVM test integrations

- [Ktor](ktor-extension/readme.md) parses HTML from a Ktor client response in `testApplication`.
- [Spring MockMvc](mock-mvc-extension/README.md) adds HTML assertions to a MockMvc test.

## Moving from 1.x to 2.0.0

| In 1.x | In 2.0.0 |
| --- | --- |
| `skrape(HttpFetcher)` and blocking extraction | Call `skrape(AsyncFetcher)` from a coroutine and use `response` or `extractIt`. |
| `extractIt<MyType>()` using reflection | Supply a factory such as `extractIt({ MyType() }) { value -> … }`. |
| Public Jsoup nodes | Use `Doc` and `DocElement` for selections, text and attributes. |
| Parser file and charset overloads | Read and decode the input before calling `htmlDocument` or `xmlDocument`. |
| `htmlDocument(html, jsExecution = true)` | Use `BrowserFetcher.render(html)` from the optional JVM module and parse the returned HTML. |
| Per-request proxy and relaxed TLS options | Configure those options on a Ktor client you supply to `AsyncFetcher.withClient(client)`. |
| Single-value response header map | Use `Result.headers` or `httpHeaderValues(name)` for lists of values. `httpHeader(name)` still returns the first value. |
| Maven artifact `skrapeit` | Use `it.skrape:skrapeit-jvm` for Maven JVM projects. |

## Get in touch
If you need help, have questions on how to use skrape{it} or want to discuss features please don't hesitate to use the projects discussions section on [GitHub](https://github.com/skrapeit/skrape.it/discussions) or raise an [issue](https://github.com/skrapeit/skrape.it/issues) if you found a bug.

* Issues: You can raise issues on [GitHub](https://github.com/skrapeit/skrape.it/issues).
* Discussions / Questions: Use the [Discussions section](https://github.com/skrapeit/skrape.it/discussions) or join the [#skrape-it](https://kotlinlang.slack.com/archives/CSPDWD4R4) channel on the Kotlin Slack.
* Twitter: Follow [@skrape_it](https://twitter.com/skrape_it) on Twitter for updates and release notifications.
* Stackoverflow: post or search issues on [Stackoverflow](https://stackoverflow.com/search?q=skrape)

## :sparkling_heart: Support the project
Skrape{it} is and always will be **free and open-source**. I try to reply to everyone needing help using these projects. Obviously,
the development, maintenance takes time.

However, if you are using this project and be happy with it or just want to encourage me to continue creating stuff or fund the caffeine and pizzas that fuel its development, there are few ways you can do it :-
- **Starring and sharing the project** :rocket: to help make it more popular
- Giving proper credit when you use skrape{it}, tell your friends and others about it :smiley:
- Sponsor skrape{it} with a one-time donations via PayPal by just click this button → [![Donate](https://img.shields.io/badge/-donate-blue.svg?logo=paypal)](https://www.paypal.me/skrapeit) or use the GitHub sponsors program to support on a monthly basis :sparkling_heart:

[![Stargazers repo roster for @skrapeit/skrape.it](https://reporoster.com/stars/skrapeit/skrape.it)](https://github.com/skrapeit/skrape.it/stargazers)
