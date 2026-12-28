package it.skrape.markdown

import it.skrape.core.htmlDocument
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class MarkdownTest {
    private val page = htmlDocument("""
        <head><base href="https://docs.example/guides/"><title>Index</title><style>body{}</style></head>
        <nav>Menu</nav><p>News</p>
        <article>
          <h1>Über   Kotlin</h1>
          <p>Read <strong>this</strong> <em>first</em> and <a href="../start">start</a>.</p>
          <img src="logo.png" alt="Logo">
          <blockquote><p>One<br>two</p><p>Three</p></blockquote>
          <ul><li>Install<ol start="3"><li>JVM<li>Native</ol><li>Run</ul>
          <pre><code>val x = "```"
          println(x)</code></pre>
        </article>
        <footer>End</footer>
    """.trimIndent(), baseUri = "https://docs.example/index.html")

    private val expected = listOf(
        "# Über Kotlin",
        "Read **this** *first* and [start](https://docs.example/start).",
        "![Logo](https://docs.example/guides/logo.png)",
        listOf("> One  ", "> two", ">", "> Three").joinToString("\n"),
        listOf("- Install", "", "  3. JVM", "  4. Native", "- Run").joinToString("\n"),
        """
            ````
            val x = "```"
              println(x)
            ````
        """.trimIndent(),
    ).joinToString("\n\n")

    @Test
    fun rendersWholeDocumentWithoutPageScriptsOrNavigation() {
        assertEquals(listOf("News", expected, "End").joinToString("\n\n"), page.toMarkdown())
    }

    @Test
    fun rendersSelectedArticleAndReadsFieldsFromSameTree() {
        val article = page.findSingle("article")
        assertEquals("Über Kotlin", article.findSingle("h1").text)
        assertEquals(expected, article.toMarkdown())
        assertEquals("start", article.findSingle("a").text)
    }

    @Test
    fun resolvesOnlyWebDestinationsAndProtectsLinkDelimiters() {
        val document = htmlDocument("""
            <p><a href='https://example.org/a(b)?q=1&amp;x=2'>A [B]</a>
            <a href='//cdn.example/intro'>CDN</a>
            <a href='jAvAsCrIpT:alert(1)'>Bad</a>
            <a href='data:text/plain,x'>Data</a>
            <a>None</a><img src='file:///tmp/x' alt=' *alt* '></p>
        """, baseUri = "https://docs.example/post")
        assertEquals(
            """[A \[B\]](https://example.org/a%28b%29?q=1&amp;x=2) [CDN](https://cdn.example/intro) """ +
                "Bad Data None \\*alt\\*",
            document.toMarkdown(),
        )
    }

    @Test
    fun omitsLinksAndImagesIndependently() {
        val doc = htmlDocument("<p><a href='/'>Go</a> <img src='/x' alt='map'> now", "https://ex.org/")
        assertEquals("Go ![map](https://ex.org/x) now", doc.toMarkdown(includeLinks = false))
        assertEquals("[Go](https://ex.org/) now", doc.toMarkdown(includeImages = false))
        assertEquals("Go now", doc.toMarkdown(includeLinks = false, includeImages = false))
        assertEquals("relative", htmlDocument("<a href='story'>relative</a>").toMarkdown())
    }

    @Test
    fun keepsLinksAfterExclamationMarksAndJoinsBlockLabels() {
        val doc = htmlDocument(
            "<p>Wait!<a href='/a'>Go</a></p><a href='/b'><h2>Offer</h2><p>Read more</p></a>",
            baseUri = "https://ex.org/",
        )
        val expected = """
            Wait\![Go](https://ex.org/a)

            [Offer Read more](https://ex.org/b)
        """.trimIndent()
        assertEquals(expected, doc.toMarkdown(includeImages = false))
        assertFailsWith<IllegalArgumentException> { doc.toMarkdown(maxLength = expected.length - 1) }
    }

    @Test
    fun keepsLiteralCharacterReferencesAndTrimsHeadingWhitespace() {
        val doc = htmlDocument("<h1>   News  </h1><p>a&amp;#47;b &amp;amp; c &amp; d</p>")
        val expected = """
            # News

            a\&#47;b \&amp; c & d
        """.trimIndent()
        assertEquals(expected, doc.toMarkdown())
    }

    @Test
    fun treatsDecodedMarkupAndLineMarkersAsText() {
        val doc = htmlDocument("<p># &lt;b&gt; _a_ `x` [fake](bad) \\</p><p>1. text</p><p>- list</p>")
        val escaped = """
            \# \<b\> \_a\_ \`x\` \[fake\](bad) \\

            1\. text

            \- list
        """.trimIndent()
        assertEquals(escaped, doc.toMarkdown())
    }

    @Test
    fun preservesInlineWhitespaceAcrossMixedNodesAndEscapesCode() {
        val doc = htmlDocument("<p>  A<b> bold </b>and <i> spaced </i> <code>`a`</code>!<p>雪 &amp; ☀️</p>")
        assertEquals("A **bold** and *spaced* `` `a` ``!\n\n雪 & ☀️", doc.toMarkdown())
    }

    @Test
    fun combinesAdjacentInlineRunsWithoutLeakingMarkersIntoText() {
        val doc = htmlDocument(
            "<strong>a</strong><b>b</b> <em>c</em><i>d</i> <code>e</code><code>f</code>" +
                "<ul><li><code>a`</code><code>`b</code></li></ul>",
        )
        assertEquals("**ab** *cd* `ef`\n\n- ```a``b```", doc.toMarkdown())
        assertEquals("**a**", doc.findSingle("strong").toMarkdown())
    }

    @Test
    fun preservesExclamationMarksAndBracketsInRawCode() {
        val doc = htmlDocument("<pre>!<b>[</b></pre><code>!<span>[</span></code>")
        val expected = """
            ```
            ![
            ```

            `![`
        """.trimIndent()
        assertEquals(expected, doc.toMarkdown())
    }

    @Test
    fun ignoresInertAndHiddenContentAndRecoversMalformedMarkup() {
        val doc = htmlDocument("""
            <body><script>bad()</script><style>bad</style><template><a>bad</a></template>
            <noscript>bad</noscript><iframe>bad</iframe><svg><text>bad</text></svg>
            <article><p hidden>bad</p><p>first<p><span>second
        """)
        assertEquals("first\n\nsecond", doc.toMarkdown())
        assertEquals("", doc.findSingle("script").toMarkdown())
    }

    @Test
    fun keepsExplicitBreaksAndNestedListIndentation() {
        val doc = htmlDocument("<ol start='10'><li>one<br>line<ul><li>A<li>B</ul><li>two</ol>")
        val lines = listOf("10. one  ", "    line", "    - A", "    - B", "11. two")
        assertEquals(lines.joinToString("\n"), doc.toMarkdown())
    }

    @Test
    fun rejectsExcessOutputIncludingEscapesPrefixesAndDelimiters() {
        val doc = htmlDocument("<h1>A*</h1>")
        assertEquals("# A\\*", doc.toMarkdown(maxLength = 5))
        assertFailsWith<IllegalArgumentException> { doc.toMarkdown(maxLength = 4) }
        assertFailsWith<IllegalArgumentException> { doc.toMarkdown(maxLength = 0) }
        assertFailsWith<IllegalArgumentException> { doc.toMarkdown(maxLength = 1_000_001) }
        val quote = htmlDocument("<blockquote>123</blockquote>")
        assertFailsWith<IllegalArgumentException> { quote.toMarkdown(maxLength = 4) }
        assertFailsWith<IllegalArgumentException> { htmlDocument("<pre>123</pre>").toMarkdown(maxLength = 10) }
        assertFailsWith<IllegalArgumentException> { htmlDocument("<p>${"`".repeat(1000)}").toMarkdown(maxLength = 16) }
    }

    @Test
    fun rejectsExcessiveDepthEvenWhenThereIsLittleOutput() {
        val doc = htmlDocument("<span>".repeat(1000) + "x")
        assertFailsWith<IllegalArgumentException> { doc.toMarkdown() }
    }
}
