package it.skrape.script.host

import it.skrape.internal.parser.Parser
import it.skrape.internal.parser.nodes.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class DocumentStylesTest {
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
