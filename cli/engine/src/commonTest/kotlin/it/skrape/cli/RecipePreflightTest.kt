package it.skrape.cli

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class RecipePreflightTest {
    private val valid = examples.getValue("offer.json")

    private fun rejects(json: String, pointer: String, code: PreflightCode = PreflightCode.INVALID_INPUT) {
        val error = assertFailsWith<RecipeException> { Recipe.parse(json) }
        assertEquals(code, error.code)
        assertEquals(pointer, error.pointer)
        assertEquals("$code at $pointer", error.message)
        assertNull(error.cause)
    }

    @Test
    fun rejectsMalformedInputUnknownPropertiesAndExecutableConversions() {
        for (invalid in listOf("", "{", "[]", "true", valid + valid, "[".repeat(5000))) rejects(invalid, "")
        val later = valid.replace("\"recipeVersion\": 1", "\"recipeVersion\": 2")
        rejects(later, "/recipeVersion", PreflightCode.UNSUPPORTED_VERSION)
        rejects(valid.replace("\"selector\":", "\"script\":\"secret\",\"selector\":"), "")
        rejects(valid.replace("\"type\":", "\"exec\":\"secret\",\"type\":"), "/fields/1")
        rejects(valid.replace("uint", "eval"), "/fields/1/type", PreflightCode.UNSUPPORTED_OPERATION)
        rejects(valid.replace("one", "first"), "/fields/0/expect", PreflightCode.UNSUPPORTED_OPERATION)
        rejects(valid.replace("uint", "url"), "/fields/1/attr")
        rejects(valid.replace("price", "variant"), "/fields/1/key", PreflightCode.DUPLICATE_ID)
    }

    @Test
    fun checksTypesAndCardinalityRatherThanCoercingStrings() {
        for (badCount in listOf("-1", "00", "null", "true", "\"1\"", "9007199254740992")) {
            rejects(valid.replace("\"expectRows\": 1", "\"expectRows\": $badCount"), "/expectRows")
        }
        rejects(valid.replace("\"uint\"", "null"), "/fields/1/type")
        rejects(valid.replace("\"\"", "0"), "/fields/0/css")
        rejects(valid.replace("data-eur-cents", "UpperCase"), "/fields/1/attr")
        rejects(valid.replace("price", "not/valid"), "/fields/1/key")
        val prefix = valid.substringBefore("[\n")
        rejects(prefix + "[]}", "/fields")
        val fields = List(33) { """{"key":"v$it","css":"","expect":"many"}""" }
        rejects(prefix + fields.joinToString(prefix = "[", postfix = "]}"), "/fields")
    }

    @Test
    fun rejectsRepeatedMembersEvenWithUnicodeEscapesAndAllowsColonsInStrings() {
        rejects(valid.replace("\"selector\":", "\"selector\":\"x\",\"selector\":"), "")
        rejects(valid.replace("\"type\":", "\"\\u0074ype\":\"eval\",\"type\":"), "")
        rejects(valid.replace("price", "line\nbreak"), "")
        Recipe.parse(valid.replace(".now", """[data-name=\"a:b\"]"""))
    }

    @Test
    fun compilesEverySelectorBeforeReadingAnyDocument() {
        rejects(valid.replace("main[data-offer]", "["), "/selector", PreflightCode.INVALID_CSS)
        rejects(valid.replace(".now", ":not("), "/fields/1/css", PreflightCode.INVALID_CSS)
        rejects(valid.replace(".now", " "), "/fields/1/css", PreflightCode.INVALID_CSS)
        rejects(valid.replace(".now", "a".repeat(1025)), "/fields/1/css", PreflightCode.INVALID_LIMIT)
        val nested = ":not(".repeat(80) + "*" + ")".repeat(80)
        rejects(valid.replace(".now", nested), "/fields/1/css", PreflightCode.INVALID_LIMIT)
        rejects(" ".repeat(128 * 1024) + valid, "", PreflightCode.INVALID_LIMIT)
    }

    @Test
    fun declinesPotentiallyUnboundedRegexAndNestedSubtreeWork() {
        for (selector in listOf(":matches(a+)", """a:\\6d atches(a+)""", "[x~=foo]", "a:has(i:has(q))")) {
            rejects(valid.replace(".now", selector), "/fields/1/css", PreflightCode.UNSUPPORTED_OPERATION)
        }
    }
}
