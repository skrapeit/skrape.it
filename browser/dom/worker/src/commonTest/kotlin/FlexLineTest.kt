package it.skrape.script.host

import it.skrape.internal.parser.Parser
import it.skrape.internal.parser.nodes.select
import kotlin.test.Test
import kotlin.test.assertEquals

class FlexLineTest {
    @Test
    fun redistributesNestedGridsBeforeMeasuringTheirChildren() {
        val document = Parser.parse(
            """<style>
            body{margin:0}main{display:flex;width:540px;height:80px;gap:12px;align-items:center}
            aside{width:128px;height:50px;margin-left:10px}
            nav{flex:1;display:grid;grid-template-columns:repeat(2,1fr);grid-auto-rows:40px;gap:10px}
            </style><main><aside></aside><nav><a></a><a></a></nav></main>""",
            "",
        )
        val styles = DocumentStyles(document, emptyMap())
        val cells = document.select("a")
        val second = styles.box(cells.last())
        assertEquals(350.0, second.x)
        assertEquals(190.0, second.width)
        assertEquals(20.0, second.y)
        assertEquals(150.0, styles.box(cells.first()).x)
        assertEquals(15.0, styles.box(document.select("aside").first()).y)
    }

    @Test
    fun positionsColumnsAcrossBothAxesAndExcludesHiddenAndFloatingItems() {
        val document = Parser.parse(
            """<style>body{margin:0}
            main{display:flex;flex-direction:column;justify-content:space-between;align-items:center;
            width:200px;height:200px;gap:12px}
            a{width:40px;height:30px}
            </style><main><a></a><i hidden></i><a style="position:absolute;left:8px"></a>
            <a style="align-self:flex-end"></a><a></a></main>""",
            "",
        )
        val styles = DocumentStyles(document, emptyMap())
        val cells = document.select("a").map(styles::box)
        assertEquals(listOf(80.0, 8.0, 160.0, 80.0), cells.map(Box::x))
        assertEquals(listOf(0.0, 0.0, 85.0, 170.0), cells.map(Box::y))
    }

    @Test
    fun splitsSpaceByWeightAndHonoursMarginsAndBasis() {
        val document = Parser.parse(
            """<style>body{margin:0}main{display:flex;width:410px;height:80px;gap:10px;align-items:stretch}
            a{flex:1 1 50px;margin:5px 0}b{flex-basis:50px;flex-grow:2}
            </style><main><a></a><b></b></main>""",
            "",
        )
        val styles = DocumentStyles(document, emptyMap())
        val first = styles.box(document.select("a").first())
        val second = styles.box(document.select("b").first())
        assertEquals(150.0, first.width)
        assertEquals(70.0, first.height)
        assertEquals(160.0, second.x)
        assertEquals(250.0, second.width)
        assertEquals(80.0, second.height)
    }
}
