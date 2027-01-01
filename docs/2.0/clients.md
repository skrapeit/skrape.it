# One rule across Kotlin, CLI and MCP

Use the same CSS selector across all three interfaces. Kotlin maps the result
to a type. The CLI and MCP share a JSON recipe. [Choose a client](introduction.md)
if you only need one path.

**Example.** A shop sells a phone and a case. Both prices use the same CSS class. The
[example page](../../cli/contracts/v1/examples/a.html) puts the case first.

```html
<aside><span class="now" data-eur-cents="999">Case</span></aside>
<main data-offer="NX1-256-BK"><span class="now" data-eur-cents="49900">499,00 €</span></main>
```

Select the product row first. Read its variant and the price in integer
cents from that row. All three examples return `NX1-256-BK` and `49900`.

## Kotlin Multiplatform

Use Kotlin when the result belongs in application code. Save the HTML above
as `offer.html`. Run this example as `Main.kt` in the [JVM quickstart](README.md).
The extractor can live in shared code. Only the file read uses the JVM.

```kotlin
import it.skrape.core.extract
import it.skrape.core.extractor
import it.skrape.core.htmlDocument
import java.io.File

data class Offer(val variant: String, val price: Int)

val offer = extractor {
    findSingle("main[data-offer]") {
        Offer(
            variant = requireNotNull(attribute("data-offer")),
            price = findSingle(".now") { requireNotNull(attribute("data-eur-cents")).toInt() },
        )
    }
}

fun main() {
    val result = htmlDocument(File("offer.html").readText()).extract(offer)
    check(result == Offer("NX1-256-BK", 49900))
    println(result)
}
```

## Native CLI

Use the [CLI preview](../cli/first-job.md) to return JSON, save a run or
check a changed page in CI. From the repository root, run the checked-in
[recipe](../../cli/contracts/v1/examples/offer.json) on the same offer.

```sh
skrape extract cli/contracts/v1/examples/a.html --source shop --recipe cli/contracts/v1/examples/offer.json
```

The recipe requires one row and one match per field. The Kotlin example
uses `findSingle` to enforce the same counts. If two prices appear,
check the `FIELD_COUNT` diagnostic and the evidence for both candidates.

## Local MCP server

Use [MCP](../cli/local-mcp.md) when an agent should work with a named
capture. The host starts the same executable with `--document shop=…`.
The client calls `extract_rows` with that handle and the recipe as a JSON
object. It gets the same rows and field references as the CLI.

Kotlin, CLI and MCP share the HTML parser and selector implementation.
CLI and MCP also share the recipe evaluator. A Kotlin extractor can use
application types and custom logic. A recipe contains only the operations
the host advertises. [See how the pieces fit together](architecture.md).

## When the price needs JavaScript

Use a capture from an authorized browser if it already shows the right
variant. Otherwise try [domBrowser](browser.md) for a scripted quote or
[an interactive CLI session](../../cli/dom/session.md) for a sequence of
actions. Wait for the selected SKU before accepting the price.
