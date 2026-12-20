package it.skrape.browser.dom

import it.skrape.browser.BrowserRequest
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.contains
import strikt.assertions.isEqualTo

@Tag("dom-runtime")
internal class DomPreviewTest {
    @Test
    fun keepsBoxOwnersAlignedWithTheSerializedLightDom() = runBlocking<Unit> {
        val html = """
            <div><template></template><template shadowrootmode=open>inside</template><template
            shadowrootmode=closed></template><a href="/ok">OK</a></div>
        """.trimIndent()
        DomPageSession(html).use { page ->
            val preview = page.preview()
            expectThat(preview.layout.boxes.map { it.tag })
                .isEqualTo(listOf("body", "div", "template", "template", "a"))
            expectThat(preview.layout.boxes.last().parent).isEqualTo(1)
            expectThat(preview.textRuns.map { it.owner to it.text }).isEqualTo(listOf(4 to "OK"))
        }
    }

    @Test
    fun keepsRunsInTreeOrderWithoutChangingThePage() = runBlocking<Unit> {
        val html = """
            <style>p {font-size:20px;line-height:1.5} b {color:#135}</style>
            <p data-lab-text="mine">Hi <b>🍐:|</b><i hidden>secret</i><br>end</p>
        """.trimIndent()
        DomPageSession(html).use { page ->
            val before = page.snapshot()
            val preview = page.preview()
            expectThat(preview.layout.document.html).isEqualTo(before.html)
            expectThat(preview.truncated).isEqualTo(false)
            expectThat(preview.styles[1].lineHeight).isEqualTo("30px")
            expectThat(preview.styles[2].fontSize).isEqualTo("20px")
            expectThat(preview.styles[2].color).isEqualTo("#135")
            expectThat(preview.textRuns.map { it.owner to it.text })
                .isEqualTo(listOf(1 to "Hi ", 2 to "🍐:|", 4 to "\n", 1 to "end"))
            val next = page.preview(read = "document.querySelector('b').textContent") {
                javascript("document.querySelector('b').textContent = '42'")
            }
            expectThat(next.scriptResult).isEqualTo("42")
            expectThat(next.textRuns[1].text).isEqualTo("42")
            expectThat(preview.textRuns[1].text).isEqualTo("🍐:|")
            expectThat(page.inspect().document.html).isEqualTo(next.layout.document.html)
            expectThat(page.preview().scriptResult).isEqualTo(null)
        }
    }

    @Test
    fun previewKeepsInheritedTypographyAndImageSizingOnTheRightBoxes() = runBlocking<Unit> {
        val html = """
            <style>
              article { font-family: serif; font-weight: 700; font-style: italic; text-align: center }
              span { padding: 1px 2px 3px 4px; margin: 0 5px 0 6px; border-radius: 7px; background-color: #abc;
                     position: relative; opacity: 0.5; text-decoration: underline }
              img { display: block; width: 120px; max-width: 180px; object-fit: cover; object-position: top }
            </style>
            <article><span>Offer</span><img></article>
        """.trimIndent()
        DomPageSession(html).use { page ->
            val preview = page.preview()
            fun style(tag: String) = preview.styles[preview.layout.boxes.indexOfFirst { it.tag == tag }]
            val label = style("span")
            expectThat(listOf(label.fontFamily, label.fontWeight, label.fontStyle, label.textAlign))
                .isEqualTo(listOf("serif", "700", "italic", "center"))
            expectThat(listOf(label.paddingTop, label.paddingRight, label.paddingBottom, label.paddingLeft))
                .isEqualTo(listOf("1px", "2px", "3px", "4px"))
            expectThat(listOf(label.marginRight, label.marginLeft, label.borderRadius))
                .isEqualTo(listOf("5px", "6px", "7px"))
            expectThat(listOf(label.position, label.opacity, label.textDecoration, label.backgroundColor))
                .isEqualTo(listOf("relative", "0.5", "underline", "#abc"))
            val image = style("img")
            expectThat(listOf(image.display, image.width, image.maxWidth, image.objectFit, image.objectPosition))
                .isEqualTo(listOf("block", "120px", "180px", "cover", "top"))
        }
    }

    @Test
    fun capturesOnlyTheRequestedExpressionAndBoundsText() = runBlocking<Unit> {
        DomPageSession("<p>${"a".repeat(70_000)}</p>").use { page ->
            expectThat(page.preview(read = "''").scriptResult).isEqualTo("")
            val frame = page.preview()
            expectThat(frame.truncated).isEqualTo(true)
            expectThat(frame.layout.truncated).isEqualTo(false)
        }
    }

    @Test
    fun capturesOnlyTheFinalDocumentAndItsExternalStylesheet() = runBlocking<Unit> {
        val root = "https://example.test/"
        val backend = DomBackend(BundledRenderer(), { request ->
            when (request.url) {
                root -> response(
                    "<form action='/next'><input name=q><button id=go name=go value=yes>Go</button></form>",
                )
                "${root}next?q=a+b&go=yes" -> response(
                    """<link rel="stylesheet" href="/color.css"><p>done</p>""",
                )
                "${root}color.css" -> response("p{color:#057}")
                else -> error("Unexpected URL ${request.url}")
            }
        })
        val preview = backend.renderWithPreview(BrowserRequest(root).apply {
            actions {
                fill("input", "a b")
                click("#go")
            }
        })
        expectThat(preview.layout.document.url).isEqualTo("${root}next?q=a+b&go=yes")
        expectThat(preview.trace?.responses?.size).isEqualTo(3)
        expectThat(preview.textRuns.single().text).isEqualTo("done")
        expectThat(preview.styles.last().color).isEqualTo("#057")
    }

    @Test
    fun resetRestoresValuesAndSubmitHandlersCanCancelNavigation() = runBlocking<Unit> {
        val html = """
            <form><input value=before><button type=reset>Reset</button><button id=go>Go</button></form>
            <script>document.querySelector('form').onsubmit = e => {
                e.preventDefault()
                document.title = e.submitter.id + document.querySelector('input').value
            }</script>
        """.trimIndent()
        DomPageSession(html).use { page ->
            val result = page.preview {
                fill("input", "after")
                click("[type=reset]")
                click("#go")
            }
            expectThat(result.layout.document.navigation).isEqualTo(null)
            expectThat(result.layout.document.html).contains("<title>gobefore</title>")
        }
    }

    @Test
    fun plainRendersSkipStylesheetsAndPreviewsLimitDistinctRequests() = runBlocking<Unit> {
        val root = "https://example.test/"
        val html = buildString {
            append("<link rel=stylesheet href=/a.css media=print>")
            append("<link rel=stylesheet href=/b.css disabled>")
            repeat(20) { index ->
                repeat(2) { append("<link rel=stylesheet href=/$index.css#$it>") }
            }
            append("<p>Test</p>")
        }
        val browser = DomBackend(BundledRenderer(), { response(if (it.url == root) html else "p{color:red}") })
        expectThat(browser.renderWithTrace(BrowserRequest(root)).responses.size).isEqualTo(1)
        val urls = browser.renderWithPreview(BrowserRequest(root)).trace?.responses?.map { it.url }
        expectThat(urls).isEqualTo(listOf(root) + List(16) { "$root$it.css" })
    }
}
