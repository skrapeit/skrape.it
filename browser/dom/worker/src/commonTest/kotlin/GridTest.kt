package it.skrape.script.host

import it.skrape.internal.parser.Parser
import it.skrape.internal.parser.nodes.*
import kotlin.test.Test
import kotlin.test.assertEquals

class GridTest {
    @Test
    fun apportionsFreeSpaceAndSkipsMissingAndPositionedItems() {
        val document = Parser.parse(
            """<style>
            body{margin:0} main{display:grid;width:500px;gap:8px 10px;
            grid-template-columns:120px 1fr 2fr;grid-auto-rows:40px}
            #float{position:absolute;left:25px} #third{padding:3px;margin:2px}
            </style><main><a>A</a><i hidden></i><a>B</a><i id=float></i>
            <a id=third>C</a><a>D</a></main><footer></footer>""",
            "",
        )
        val styles = DocumentStyles(document, emptyMap())
        val cells = document.select("a").map(styles::box)
        assertEquals(listOf(0.0, 130.0, 262.0, 0.0), cells.map(Box::x))
        assertEquals(listOf(120.0, 120.0, 236.0, 120.0), cells.map(Box::width))
        assertEquals(listOf(0.0, 0.0, 2.0, 48.0), cells.map(Box::y))
        assertEquals(36.0, cells[2].height)
        assertEquals(88.0, styles.box(document.select("footer").first()).y)
    }

    @Test
    fun repeatsTracksAndAdvancesPastTheTallestItem() {
        val document = Parser.parse(
            """<main style="width:300px;display:grid;grid-template-columns:repeat(2, 1fr);gap:10px">
            <div style="height:20px"></div><div style="height:32px"></div><div></div></main>""",
            "",
        )
        val styles = DocumentStyles(document, emptyMap())
        val last = document.select("div").last()
        assertEquals(50.0, styles.box(last).y)
        assertEquals(145.0, styles.box(last).width)
        val grid = document.select("main").first()
        grid.attr("style", "display:grid;width:300px;grid-template-columns:25% 1fr 1fr")
        styles.attributeChanged(grid, "style")
        assertEquals(195.5, styles.box(last).x)
        assertEquals(8.0, styles.box(last).y)
    }

    @Test
    fun responsiveColumnsCollapseOnlyEmptyAutoFitTracks() {
        fun widths(mode: String): List<Double> {
            val html = """<main style="width:620px;display:grid;gap:10px;
                grid-template-columns:repeat($mode, minmax(180px, 1fr))">
                <a>A</a><a hidden>B</a><a>C</a></main>"""
            val document = Parser.parse(html, "")
            val styles = DocumentStyles(document, emptyMap())
            return document.select("a").map { styles.box(it).width }
        }
        assertEquals(listOf(305.0, 0.0, 305.0), widths("auto-fit"))
        assertEquals(listOf(200.0, 0.0, 200.0), widths("auto-fill"))
        assertEquals(listOf(180.0, 0.0, 180.0), widths("4"))
    }

    @Test
    fun fallsBackToBlockFlowForInvalidOrOversizedTracks() {
        for (tracks in listOf("repeat(999999999, 1fr)", "repeat(0, 1fr)", "1fr -2px", "NaNfr", "auto", "repeat(2, 1fr 2fr)")) {
            val document = Parser.parse(
                """<main style="width:300px;display:grid;grid-template-columns:$tracks">
                <div style="height:20px"></div><div></div></main>""",
                "",
            )
            val last = DocumentStyles(document, emptyMap()).box(document.select("div").last())
            assertEquals(28.0, last.y, tracks)
            assertEquals(300.0, last.width, tracks)
        }
    }
}
