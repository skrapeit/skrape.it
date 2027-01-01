# Monitor a price with Kotlin

Detect a price drop by comparing two observations of the same item.

**Example.** A pair of headphones costs €129. You want one notification when it drops below €100.
Checking the price every morning should never send the same alert twice in a row.

## Compare two saved pages

The shop publishes an integer price in cents. Read the value on the product you follow.
That keeps a discount on a recommended accessory out of the comparison.

Replace `Main.kt` in the [JVM quickstart](../README.md) and run `gradle run`.

```kotlin
import it.skrape.core.extract
import it.skrape.core.extractor
import it.skrape.core.htmlDocument
import it.skrape.fetcher.skrape

val price = extractor {
    "#headphones .price" {
        requireNotNull(attribute("data-eur-cents")).toInt()
    }
}

fun crossed(previous: Int, current: Int, limit: Int) =
    previous >= limit && current < limit

fun main() {
    val yesterday = """<div id="headphones"><b class="price" data-eur-cents="12900">€129</b></div>"""
    val today = """<div id="headphones"><b class="price" data-eur-cents="9900">€99</b></div>"""
    val before = htmlDocument(yesterday).extract(price)
    val now = htmlDocument(today).extract(price)

    check(crossed(before, now, 10_000))
    check(!crossed(before, 10_000, 10_000))
    check(!crossed(now, now, 10_000))
    println(now) // 9900
}

suspend fun currentPrice(url: String) = skrape(url, price)
```

## Check again tomorrow

Run `currentPrice` from a scheduled task. On the first successful run, store the price
under the product ID. On subsequent runs, compare it with the last saved value, send
the alert if it crossed the limit, then save the new price.

Keep the last valid price when a request fails or the attribute disappears. A missing
value should never trigger a bargain alert. For a shop that fills in prices later,
[wait for the price with a browser](javascript.md).

Prefer a hosted schedule? [Create a feed](feedapi.md) and use a
[change notification](https://docs.skrape.it/feeds#webhooks) to trigger the comparison.
