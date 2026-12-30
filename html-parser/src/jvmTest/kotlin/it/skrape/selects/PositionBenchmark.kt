package it.skrape.selects

import it.skrape.core.htmlDocument
import kotlin.time.measureTime

/** Run manually. Check the selected elements, never assert elapsed time. */
internal fun main() {
    val selectors = listOf(
        "li", "li:nth-child(odd)", "li:nth-last-child(odd)", "li:nth-of-type(odd)", "li:nth-last-of-type(odd)",
    )
    println("JVM ${System.getProperty("java.version")}, median of 7 queries in microseconds")
    for (size in listOf(1_500, 5_000, 10_000, 20_000)) {
        val page = htmlDocument("<ul>" + "<li>x</li>".repeat(size) + "</ul>")
        for (selector in selectors) {
            val expected = if (selector == "li") size else size / 2
            fun query() = check(page.findAll(selector).size == expected)
            repeat(if (size == 1_500) 20 else 2) { query() }
            val median = List(7) { measureTime { query() } }.sorted()[3]
            println("$size $selector ${median.inWholeMicroseconds}")
        }
    }
}
