package it.skrape.script.host

import it.skrape.internal.parser.Parser
import it.skrape.internal.parser.nodes.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class DescendantPathTest {
    private val tree = Parser.parse(
        """<main id="root"><i id="first" data-key="a]b"></i><b id="last" data-key></b></main>""",
        "",
    ).select("main").first()

    @Test
    fun matchesDescendantsInDocumentOrderWithLiteralAttributeValues() {
        fun ids(path: String) = assertNotNull(DescendantPath.compile(path)).select(tree).map { it.id() }.toList()

        assertEquals(listOf("first", "last"), ids(".//*[@id]"))
        assertEquals(listOf("first"), ids("""//i[@data-key = "a]b"]"""))
        assertEquals(listOf("last"), ids(".//*[@data-key='']"))
        assertEquals(emptyList(), ids(".//*[@missing='']"))
    }

    @Test
    fun rejectsUnsupportedStepsAndUnboundedExpressions() {
        val terms = List(17) { "starts-with(name(), 'prefix')" }.joinToString(" or ")
        for (path in listOf("//", "//i/b", "//i[1]", "//*[@x or @y]", "//*[@*[$terms]]", "//" + "a".repeat(2048))) {
            assertNull(DescendantPath.compile(path))
        }
    }
}
