package it.skrape.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue

class JsonLdTest {
    @Test
    fun keepsParsedScriptTextAndPositionsAcrossTheHeadAndBody() {
        val raw = """  {"@context":"https://schema.org","name":"A &amp; B < C"}""" + "\n"
        val page = htmlDocument(
            """
            <head>
              <script>throw new Error('inert')</script>
              <script TYPE=" Application/LD+JSON ; charset=utf-8 ">$raw</script>
              <script type="application/json">{}</script>
            </head>
            <body>
              <script type="application/ld+json-extra">{}</script>
              <script type="application/ld+json">broken</script>
              <script type="application/ld+json" src="https://example.invalid/data"></script>
              <script type="application/ld+json">[{},{}]</script>
            </body>
            """.trimIndent(),
        )
        val blocks = page.extract(jsonLdBlocks)
        assertEquals(listOf(1, 4, 5, 6), blocks.map { it.scriptIndex })
        assertEquals(listOf(raw, "broken", "", "[{},{}]"), blocks.map { it.raw })
    }

    @Test
    fun rejectsNonAsciiLookalikesInMediaTypes() {
        val html = """<script type="application/ld+jſon">{}</script>"""
        assertTrue(htmlDocument(html).extract(jsonLdBlocks).isEmpty())
    }

    @Test
    fun keepsRepeatedAndTemplateScriptsAsSeparateBlocks() {
        val script = """<script type="application/ld+json">{}</script>"""
        val blocks = htmlDocument("<template>$script</template>$script").extract(jsonLdBlocks)
        assertEquals(listOf(0, 1), blocks.map { it.scriptIndex })
        assertEquals(listOf("{}", "{}"), blocks.map { it.raw })
    }

    @Test
    fun scopesScriptPositionsToTheSelectedTreeIncludingTheRoot() {
        val page = htmlDocument(
            """
            <script type="application/ld+json">1</script>
            <article><script></script><script type="application/ld+json">2</script></article>
            <script type="application/ld+json">3</script>
            """.trimIndent(),
        )
        val article = page.findSingle("article")
        val block = article.extract(jsonLdBlocks).single()
        assertEquals(1, block.scriptIndex)
        assertEquals("2", block.raw)
        assertEquals(0, article.findLast("script").extract(jsonLdBlocks).single().scriptIndex)
        assertTrue(article.findFirst("script").extract(jsonLdBlocks).isEmpty())
    }

    @Test
    fun checksLengthInUtf16CodeUnitsBeforeCallingTheDecoder() {
        val raw = """{"name":"雪☀️💡"}"""
        val block = block(raw)
        var calls = 0
        val readLength = { source: String ->
            calls++
            source.length
        }
        assertFailsWith<IllegalArgumentException> { block.decode(maxLength = raw.length - 1, decoder = readLength) }
        assertEquals(0, calls)
        assertEquals(raw.length, block.decode(maxLength = raw.length, decoder = readLength))
        assertEquals(1, calls)
        assertEquals(raw, block.raw)
    }

    @Test
    fun ignoresBracketsAndEscapedQuotesInsideStringsWhenCountingContainers() {
        val raw = """{"name":"\\\"[[{{","other":"\\","@graph":[{}]}"""
        val block = block(raw)
        assertEquals(raw, block.decode(maxDepth = 3) { it })
        assertFailsWith<IllegalArgumentException> { block.decode(maxDepth = 2) { error("must not decode") } }
    }

    @Test
    fun boundsDeepInputAndRejectsInvalidLimitsEvenForSmallBlocks() {
        val exact = "[".repeat(64) + "]".repeat(64)
        assertEquals(exact, block(exact).decode { it })
        assertFailsWith<IllegalArgumentException> { block("]").decode { error("must not decode") } }
        val deep = block("[".repeat(10_000) + "]".repeat(10_000))
        assertFailsWith<IllegalArgumentException> { deep.decode { error("must not decode") } }
        val small = block("{}")
        for (limit in listOf(0, -1, 1_000_001)) {
            assertFailsWith<IllegalArgumentException> { small.decode(maxLength = limit) { error("must not decode") } }
        }
        for (limit in listOf(0, -1, 65)) {
            assertFailsWith<IllegalArgumentException> { small.decode(maxDepth = limit) { error("must not decode") } }
        }
    }

    @Test
    fun preservesTheOriginalFailureAndDoesNotDiscardTheNextBlock() {
        val blocks = htmlDocument(
            """<script type="application/ld+json">oops</script><script type="application/ld+json">{}</script>""",
        ).extract(jsonLdBlocks)
        val problem = IllegalStateException("unknown input")
        val failure = assertFailsWith<IllegalStateException> { blocks.first().decode<String> { throw problem } }
        assertSame(problem, failure)
        assertEquals(0, blocks.first().scriptIndex)
        assertEquals("oops", blocks.first().raw)
        assertEquals("{}", blocks.last().decode { it })
    }

    private fun block(raw: String) =
        htmlDocument("""<script type="application/ld+json">$raw</script>""").extract(jsonLdBlocks).single()
}
