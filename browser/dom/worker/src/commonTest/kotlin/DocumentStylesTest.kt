package it.skrape.script.host

import it.skrape.internal.parser.Parser
import it.skrape.internal.parser.nodes.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class DocumentStylesTest {
    @Test
    fun recognizesSupportedDeclarationsWithOrWithoutParentheses() {
        assertTrue(supportsCss("(display: grid)"))
        assertTrue(supportsCss("width", ".5rem"))
        assertTrue(supportsCss("color: var(--theme, red)"))
        assertFalse(supportsCss("width", "1.5.2px"))
        assertFalse(supportsCss("--key", "x; color: red"))
        assertFalse(supportsCss("unknown", "var(--x)"))
    }

    @Test
    fun keepsPseudoRulesScopedAcrossMediaQueriesAndEdits() {
        val document = Parser.parse(
            """
            <style media="not print">
              p::after { content: "small" }
              @media screen and (min-width: 60em) { p:after { content: "wide" } }
              @media print { p::after { content: "paper" } }
            </style>
            <p style="color: green">result</p>
            """.trimIndent(),
            "",
        )
        val styles = DocumentStyles(document, emptyMap())
        val p = document.select("p").first()
        assertEquals("\"wide\"", styles.computed(p, "content", "after"))
        assertEquals("none", styles.computed(p, "content", "before"))
        assertEquals("green", styles.computed(p, "color", "after"))
        assertEquals("", styles.computed(p, "content"))
        val sheet = styles.inlineSheet(document.select("style").first())
        assertNull(sheet.edit(1, null))
        styles.invalidate()
        assertEquals("\"small\"", styles.computed(p, "content", "after"))
    }

    @Test
    fun rejectsInvalidStyleEditsWithoutChangingExistingRules() {
        val original = """p { content: "}" }"""
        val sheet = InlineSheet(original)
        assertEquals("IndexSizeError", sheet.edit(1, null))
        assertEquals("SyntaxError", sheet.edit(0, "a{}b{}"))
        assertEquals("SyntaxError", sheet.edit(0, "a{"))
        assertEquals("QuotaExceededError", sheet.edit(0, "a".repeat(512 * 1024)))
        assertEquals(original, sheet.css)
        assertEquals(1, sheet.rules.size)
    }

    @Test
    fun keepsShorthandsAndCaseSensitiveVariablesDuringStyleEdits() {
        val css = """margin:1px 2px; --Key:"a;b"; WIDTH:4px; width:8px"""
        assertEquals("8px", inlineProperty(css, "Width"))
        assertEquals("", inlineProperty(css, "--key"))
        assertNull(editStyle(css, "width", "8px"))
        assertEquals("""margin: 1px 2px; --Key: "a;b";""", editStyle(css, "width", ""))
        assertEquals("", editStyle("margin:1px", "margin", ""))
    }

    @Test
    fun neverWritesBackPartialStyleAttributes() {
        val full = (1..2048).joinToString(";") { "--p$it: x" }
        assertNull(editStyle(full, "width", "10px"))
        assertNull(editStyle("$full; color: red", "--p1", "y"))
    }

    @Test
    fun filtersLinkedStylesheetsBeforeRequestingTheirUrls() {
        val document = Parser.parse(
            """
            <link rel="stylesheet" media="print, screen and (min-width: 80rem)" href="wide.css">
            <link rel="stylesheet" media="(max-width: 1279px)" href="narrow.css">
            <link rel="stylesheet" media="(unknown: true)" href="other.css">
            """.trimIndent(),
            "https://example.test/",
        )
        val requests = mutableListOf<String>()
        val bridge = DomBridge()
        document.select("link").forEach { link ->
            bridge.loadStylesheet(link) { url, _ ->
                requests += url
                null
            }
        }
        assertEquals(listOf("https://example.test/wide.css"), requests)
    }

    @Test
    fun filtersOnlyMandatorySubjectClassesAndPreservesCascadeOrder() {
        val extra = (1..80).joinToString("") { ".unused$it{height:80px}" }
        val document = Parser.parse(
            """<style>
                $extra
                .outer div{width:50px}
                .outer > div{height:20px}
                .first + div{margin-top:5px}
                .first ~ div{padding-top:2px}
                div.row{height:32px}
                .outer .row.other{height:40px}
                .outer .row[data-key=".skip"]{height:42px}
                .first{color:green}
            </style>
            <main class="outer"><div class="first"></div><div data-key=".skip"></div></main>""",
            "",
        )
        val styles = DocumentStyles(document, emptyMap())
        val row = document.select("div").last()
        assertEquals("50px", styles[row, "width"])
        assertEquals("20px", styles[row, "height"])
        assertEquals("5px", styles[row, "margin-top"])
        assertEquals("2px", styles[row, "padding-top"])
        for (classes in listOf("other\tROW", "ü row other", "x".repeat(4097) + " other row")) {
            row.attr("class", classes)
            styles.attributeChanged(row, "class")
            assertEquals("42px", styles[row, "height"])
        }
        row.attr("class", "other")
        styles.attributeChanged(row, "class")
        assertEquals("20px", styles[row, "height"])
    }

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
        assertEquals(130.0, second.x)
        assertEquals(styles.box(cells.first()).y, second.y)
        assertEquals(16.0, styles.box(document.select("a").first()).x)
    }

    @Test
    fun wrapsAfterTheTallestItemAndSpacesColumns() {
        val document = Parser.parse(
            """<style>body, p {margin:0} p {width:50px;height:20px}</style>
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
    fun restoresTheFullViewportAfterRemovingTheBodyMargin() {
        val document = Parser.parse("<body><p>Text</p></body>", "")
        val styles = DocumentStyles(document, emptyMap())
        val body = document.select("body").first()
        assertEquals(1264.0, styles.box(body).width)
        body.attr("style", "margin:0")
        styles.attributeChanged(body, "style")
        assertEquals(1280.0, styles.box(body).width)
    }

    @Test
    fun collapsesHeadingMarginsThroughWrappersAndBetweenSiblings() {
        val document = Parser.parse(
            """<style>body{margin:12px} h1{height:48px} p{height:36px}</style>
                <main><i hidden></i><h1>Title</h1><p>Lead</p><p>Next</p></main>""",
            "",
        )
        val styles = DocumentStyles(document, emptyMap())
        val paragraphs = document.select("p")
        val heading = document.select("h1").first()
        assertEquals(142.88, styles.box(paragraphs.last()).y, 0.001)
        assertEquals(21.44, styles.box(heading).y, 0.001)
        assertEquals(90.88, styles.box(paragraphs.first()).y, 0.001)
        assertEquals("32px", styles.computed(heading, "font-size"))
        assertEquals(12.0, styles.box(heading).x)
    }

    @Test
    fun respectsBarriersNegativeMarginsAndAuthorResets() {
        val document = Parser.parse(
            """<style>
                body {margin:0} section {padding-top:3px} p{height:20px;margin-block:10px 12px}
                #negative {margin-block-start:-5px;margin-bottom:-10px}
                #last {margin-top:-3px}
                </style><section><p>A</p><p id=negative>B</p><p id=last>C</p></section>""",
            "",
        )
        val styles = DocumentStyles(document, emptyMap())
        assertEquals(listOf(13.0, 40.0, 50.0), document.select("p").map { styles.box(it).y })
    }

    @Test
    fun resolvesFontRelativeUnitsAndInvalidatesThemAfterStyleChanges() {
        val document = Parser.parse(
            """<style>html {font-size:20px} body{font-size:125%;line-height:1.5}
                p {width:5em;margin:0;font-size:80%;padding-left:2rem}</style>
                <p><span>Example</span></p>""",
            "",
        )
        val styles = DocumentStyles(document, emptyMap())
        val p = document.select("p").first()
        val span = document.select("span").first()
        assertEquals("20px", styles.computed(span, "font-size"))
        assertEquals("30px", styles.computed(span, "line-height"))
        assertEquals(140.0, styles.box(p).width)
        assertEquals(30.0, styles.box(p).height)
        val body = document.select("body").first()
        body.attr("style", "font-size:2rem;line-height:2em")
        styles.attributeChanged(body, "style")
        assertEquals("32px", styles.computed(span, "font-size"))
        assertEquals("80px", styles.computed(span, "line-height"))
        assertEquals(200.0, styles.box(p).width)
    }

    @Test
    fun scalesDefaultMonospaceAndAddsPaddingToAutomaticHeight() {
        val document = Parser.parse(
            """<style>p {font-family:monospace;font-size:75%;line-height:2;padding:4px}</style>
                <p>Default</p><article style="font-size:20px"><p>Explicit</p></article>""",
            "",
        )
        val styles = DocumentStyles(document, emptyMap())
        val cells = document.select("p")
        assertEquals("9.75px", styles.computed(cells.first(), "font-size"))
        assertEquals(27.5, styles.box(cells.first()).height)
        assertEquals(38.0, styles.box(cells.last()).height)
    }

    @Test
    fun keepsMarginsSeparateBetweenFlexItems() {
        val document = Parser.parse(
            """<style>body{margin:0} main{display:flex;flex-direction:column} p{height:8px}</style>
                <main><p>First</p><p>Second</p></main>""",
            "",
        )
        val styles = DocumentStyles(document, emptyMap())
        assertEquals(listOf(16.0, 56.0), document.select("p").map { styles.box(it).y })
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
