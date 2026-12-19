package it.skrape.script.host

import it.skrape.internal.parser.Parser
import it.skrape.internal.parser.nodes.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class DocumentStylesTest {
    @Test
    fun measuresExplicitSingleLineFlexItemsInDocumentOrder() {
        val document = Parser.parse(
            """<main style="display:flex;gap:4px 12px;width:430px">
                <p style="width:100px;margin-left:10px"></p><i hidden></i>
                <a style="position:absolute;left:8px;width:40px"></a><p style="width:120px"></p>
            </main>""",
            "",
        )
        val styles = DocumentStyles(document, emptyMap())
        val cells = document.select("p")
        val second = styles.box(cells.last())
        assertEquals(122.0, second.x)
        assertEquals(styles.box(cells.first()).y, second.y)
        assertEquals(8.0, styles.box(document.select("a").first()).x)
    }

    @Test
    fun wrapsAfterTheTallestItemAndSpacesColumns() {
        val document = Parser.parse(
            """<style>p {width:50px;height:20px}</style>
                <main style="width:104px;display:flex;flex-wrap:wrap;gap:8px 4px;height:80px">
                  <p></p><p style="height:25px"></p><p></p>
                </main>
                <section style="display:flex;flex-direction:column;gap:7px"><p></p><p></p></section>""",
            "",
        )
        val styles = DocumentStyles(document, emptyMap())
        val cells = document.select("p").map(styles::box)
        assertEquals(54.0, cells[1].x)
        assertEquals(0.0, cells[2].x)
        assertEquals(33.0, cells[2].y)
        assertEquals(27.0, cells[4].y - cells[3].y)
    }

    @Test
    fun keepsScreenRulesAndSkipsUnsupportedBlocksAndSelectors() {
        val document = Parser.parse(
            """
            <style media="print">p { display: none }</style>
            <style>
              @media print { p { display: none } }
              p:unsupported { opacity: 0 }
              :root { --ink: blue; --cycle: var(--cycle) }
              p { color: var(--ink); opacity: var(--cycle, 0.4) }
            </style>
            <p>text</p>
            """.trimIndent(),
            "",
        )
        val styles = DocumentStyles(document, emptyMap())
        val paragraph = document.select("p").first()
        assertEquals("block", styles[paragraph, "display"])
        assertEquals("blue", styles[paragraph, "color"])
        assertEquals("0.4", styles[paragraph, "opacity"])
    }

    @Test
    fun reusesLayoutAcrossIrrelevantAttributeChangesAndInvalidatesSelectorMatches() {
        val document = Parser.parse("<style>#wide { width: 50% }</style><main style='width:300px'><p></p></main>", "")
        val styles = DocumentStyles(document, emptyMap())
        val child = document.select("p").first()
        val initial = styles.box(child)
        child.attr("aria-label", "Row")
        styles.attributeChanged(child, "aria-label")
        assertSame(initial, styles.box(child))
        child.attr("id", "wide")
        styles.attributeChanged(child, "id")
        assertEquals(150.0, styles.box(child).width)
        assertEquals("150px", styles.computed(child, "width"))
    }

    @Test
    fun appliesLogicalViewportDimensionsWithoutPuttingFixedBoxesInTheFlow() {
        val document = Parser.parse(
            "<div style='position: fixed; width: 50vw; height: 25vh'></div><p style='margin: 1rem'></p>",
            "",
        )
        val styles = DocumentStyles(document, emptyMap())
        val fixed = styles.box(document.select("div").first())
        assertEquals(640.0, fixed.width)
        assertEquals(180.0, fixed.height)
        assertEquals(16.0, styles.box(document.select("p").first()).y)
    }
}
