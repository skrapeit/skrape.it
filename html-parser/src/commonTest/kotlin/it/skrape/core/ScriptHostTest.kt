package it.skrape.core

import it.skrape.internal.parser.Parser
import it.skrape.internal.parser.nodes.Element
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ScriptHostTest {
    @Test
    fun requiresAnExplicitHostAndScriptingAndSkipsInertScripts() {
        val parser = Parser.htmlParser()
        val calls = mutableListOf<String>()
        parser.scriptHandler = { _, script ->
            calls.add(script.data())
            null }
        parser.parseInput("<script>disabled</script>", "")
        parser.scriptingEnabled = true
        parser.parseFragmentInput("<script>fragment</script>", Element("div"), "")
        parser.parseInput("<template><script>inert</script></template><script src=x>ignored</script>", "")
        parser.parseInput("<script>inline</script><script>unclosed", "")
        assertEquals(listOf("inline"), calls)
    }

    @Test
    fun resumesNestedInsertionsBeforeTheUnreadSuffixAndNormalizesLineBreaks() {
        val parser = Parser.htmlParser()
        parser.scriptingEnabled = true
        parser.scriptHandler = { _, script ->
            when (script.data()) {
                "outer" -> "<script>inner</script>3"
                "inner" -> "<b>2\r\n</b>"
                else -> error("Unexpected script")
            }
        }
        val document = parser.parseInput("1<script>outer</script>4", "")
        assertEquals("1 2 34", document.text())
    }

    @Test
    fun limitsRecursiveWritesAndResetsBetweenDocuments() {
        val parser = Parser.htmlParser()
        parser.scriptingEnabled = true
        parser.scriptHandler = { _, _ -> "<script>x</script>" }
        assertFailsWith<IllegalArgumentException> { parser.parseInput("<script>x</script>", "") }
        parser.scriptHandler = { _, _ -> "ok" }
        assertEquals("ok", parser.parseInput("<script>x</script>", "").text())
        parser.errorLimit = 1
        assertFailsWith<IllegalArgumentException> { parser.parseInput("<script>x</script>", "") }
    }
}
