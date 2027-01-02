<img width="92" align="right" src="skrape.png" alt=""/>

# skrape{it}

**Turn web pages into Kotlin objects, JSON or answers an agent can verify.**

Read a saved page, fetch a URL or click through a JavaScript app. Keep the
same extraction rule as the input changes. Test it on yesterday’s HTML before
trusting today’s results.

[Website](https://skrape.it) · [First steps](https://docs.skrape.it/) · [Recipes](https://docs.skrape.it/recipes) · [Compare tools](https://docs.skrape.it/architecture#if-you-already-use-other-tools)

| Where you work | What you get | Start here |
| --- | --- | --- |
| Kotlin app or test | Typed extractors, HTTP and assertions. Share rules between backends and mobile apps. | [Kotlin Multiplatform](docs/2.0/install.md) · [DSL](docs/2.0/dsl.md) |
| Terminal or CI | A native executable that returns JSON, records evidence and replays saved inputs offline. | [CLI](docs/cli/first-job.md) |
| AI assistant | A local MCP server with tools restricted to the files, actions or origins you choose. | [Claude, Codex or OpenCode](docs/cli/local-mcp.md) |

## Try a page you already have

**Example.** Read a title from a saved article. In a Kotlin project with
[`it.skrape:skrapeit:2.0.0-rc.3`](docs/2.0/install.md), run this without a network request.

```kotlin
import it.skrape.core.htmlDocument

fun main() {
    val title = htmlDocument("<article><h1>First light</h1></article>") {
        findSingle("article h1") { text }
    }
    println(title) // First light
}
```

Prefer the terminal? Install the [0.2.0 Developer Preview](https://github.com/skrapeit/skrape.it/releases/tag/cli-v0.2.0)
on Apple Silicon or Linux x64 with glibc. No JVM or separate browser required.

```sh
brew install skrape-it/tap/skrape
printf '%s' '<article><h1>First light</h1></article>' | skrape extract - --css 'article h1' --one
```

The first row contains `{"value":"First light"}`. Both examples require exactly
one heading. Duplicate it and the ambiguity becomes a visible failure.
[Try npx or the Linux archive](docs/cli/distribution.md) · [Map a list to Kotlin objects](docs/2.0/extractors.md).

## When a page needs a click

**domBrowser** runs supported JavaScript in a local worker bundled with the
CLI and the [JVM browser module](browser/dom/README.md#supported-hosts).
Click, fill a form or wait for a change, then extract from the resulting HTML.
For layout-dependent pages, [use Chromium](docs/2.0/browser.md#when-to-use-chromium).
Already have a rendered tab? [Hand over its HTML](cli/handoff/README.md).

- [Click through a cinema schedule](docs/2.0/recipes/javascript.md) and check which shows are available.
- [Try the Agent Challenge](https://skrape.it/#challenge). Pick the cheapest verifiable offer, then [replay all four shops](docs/cli/compare.md).
- [Test a response with Ktor or Spring](docs/2.0/recipes/webtests.md) without a live website.
- [Inspect the browser measurements](docs/2.0/performance.md) including slower cases and reproduction steps.

[Examples](examples/README.md) · [Architecture](docs/2.0/architecture.md) · [Contribute](CONTRIBUTE.md) · [MIT](LICENSE) · [Discussions](https://github.com/skrapeit/skrape.it/discussions) · [Sponsor](https://www.paypal.me/skrapeit)
