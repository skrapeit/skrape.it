package it.skrape.script.host

import it.skrape.internal.parser.Parser
import it.skrape.internal.parser.nodes.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class BlockLayoutTest {
    @Test
    fun advancesFollowingBlocksAfterInsertionRegardlessOfReadOrder() {
        val document = Parser.parse(
            """<style>body{margin:0;width:720px} a,button{display:block;height:48px}</style>
            <main><a>A</a><a>B</a></main><button>First</button><button>Second</button>""",
            "",
        )
        val styles = DocumentStyles(document, emptyMap())
        val main = document.select("main").first()
        val buttons = document.select("button")
        assertEquals(144.0, styles.box(buttons.last()).y)
        assertEquals(96.0, styles.box(main).height)
        assertEquals(96.0, styles.box(buttons.first()).y)
        assertEquals(48.0, styles.box(main.children.last()).y)

        val third = main.appendElement("a")
        styles.invalidate()
        assertEquals(96.0, styles.box(third).y)
        assertEquals("144px", styles.computed(main, "height"))
        assertEquals(listOf(144.0, 192.0), buttons.map { styles.box(it).y })
    }

    @Test
    fun countsNestedContentAndEdgesOnceAndExcludesOutOfFlowBoxes() {
        val document = Parser.parse(
            """<style>body{margin:0} section{height:auto;padding:2px;border:1px solid}
            a{display:block;height:12.5px} #absolute{position:absolute} #fixed{position:fixed}</style>
            <main><section><div>
              <a></a><a style="display:none"></a><a id=absolute></a><a id=fixed></a><a></a>
            </div></section></main><footer></footer>""",
            "",
        )
        val styles = DocumentStyles(document, emptyMap())
        val section = document.select("section").first()
        assertEquals(31.0, styles.box(document.select("main").first()).height)
        assertEquals("25px", styles.computed(section, "height"))
        assertEquals(31.0, styles.box(section).height)
        val last = document.select("a").last()
        assertEquals(15.5, styles.box(last).y)
        assertEquals(31.0, styles.box(document.select("footer").first()).y)
    }

    @Test
    fun keepsExplicitHeightsEvenWhenChildrenOverflow() {
        val document = Parser.parse(
            """<style>body{margin:0} div{height:80px}</style>
            <main><section style="height:0"><div></div></section>
            <section style="height:20px;box-sizing:border-box;padding:4px"><div></div></section>
            </main><footer></footer>""",
            "",
        )
        val styles = DocumentStyles(document, emptyMap())
        val last = document.select("div").last()
        val child = styles.box(last)
        assertEquals(4.0, child.y)
        assertEquals(20.0, styles.box(document.select("footer").first()).y)
        assertSame(child, styles.box(last))
    }

    @Test
    fun usesCollapsedSiblingMarginsAndIgnoresRelativeOffsetsForSizing() {
        val document = Parser.parse(
            """<style>body{margin:0} main{padding:2px} div{height:20px;margin:5px 0 8px}</style>
            <main><div style="position:relative;top:15px"></div><div></div></main><footer></footer>""",
            "",
        )
        val styles = DocumentStyles(document, emptyMap())
        assertEquals(listOf(22.0, 35.0), document.select("div").map { styles.box(it).y })
        assertEquals(65.0, styles.box(document.select("footer").first()).y)
    }

    @Test
    fun defersOversizedAndDeepSubtreesUntilTheirChildrenAreRequested() {
        val target = """<a style="height:16px"></a>"""
        val wide = "<i></i>".repeat(1024) + target
        val deep = "<div>".repeat(64) + target + "</div>".repeat(64)
        for (contents in listOf(wide, deep)) {
            val document = Parser.parse("<main>$contents</main>", "")
            val styles = DocumentStyles(document, emptyMap())
            val link = document.select("a").first()
            var measurements = 0
            val layout = BoxLayout(styles::get) { element ->
                if (element === link) measurements++
                element.hasAttr("style")
            }
            layout.box(document.select("main").first())
            assertEquals(0, measurements)
            assertEquals(16.0, layout.box(link).height)
            assertEquals(1, measurements)
        }
    }
}
