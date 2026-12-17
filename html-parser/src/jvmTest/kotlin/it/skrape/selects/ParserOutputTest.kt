package it.skrape.selects

import it.skrape.core.htmlDocument
import it.skrape.core.xmlDocument
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import strikt.api.expectThat
import strikt.assertions.isEqualTo

/** Exact skrape{it} output contracts. Browser trees and HTML errors are checked separately. */
class ParserOutputTest {
    @TestFactory
    fun publicOutputs(): List<DynamicTest> {
        val fixtures = checkNotNull(javaClass.getResourceAsStream("/skrape-outputs.tsv"))
        return fixtures.bufferedReader().useLines { lines ->
            lines.mapIndexed { index, line ->
                val (mode, input, selector, expected) = line.split('\t').map(::decode)
                DynamicTest.dynamicTest("$mode fixture " + (index + 1)) {
                    expectThat(extract(mode, input, selector)).isEqualTo(expected)
                }
            }.toList()
        }
    }

    private fun extract(mode: String, input: String, selector: String): String {
        val document = if (mode == "xml") xmlDocument(input) else htmlDocument(input)
        return when (mode) {
            "css" -> try {
                document.findAll(selector).joinToString("\n") { it.outerHtml }
            } catch (_: InvalidSelectorException) {
                "InvalidSelectorException"
            }
            "url" -> document.findFirst("a").absoluteUrl("href")
            "html", "xml" -> document.outerHtml + "\n" + document.text
            else -> error("Unknown fixture type $mode")
        }
    }

    private fun decode(value: String): String = value
        .replace("%0A", "\n").replace("%0D", "\r").replace("%09", "\t")
        .replace("%00", "\u0000").replace("%01", "\u0001").replace("%25", "%")
}
