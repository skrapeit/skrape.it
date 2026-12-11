package it.skrape.selects

import it.skrape.core.htmlDocument
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AttributePresenceTest {
    @Test
    fun htmlAttributePresenceIncludesBooleanEmptyAndWhitespaceValues() {
        val input = htmlDocument("""<input required disabled value="" data-note=" " aria-invalid="false">""")
            .findFirst("input")

        for (name in listOf("required", "disabled", "value", "data-note", "aria-invalid", "REQUIRED")) {
            assertTrue(input.hasAttribute(name), "Expected attribute $name to be present")
        }
        assertFalse(input.hasAttribute("missing"))
        assertFalse(htmlDocument("<input>").findFirst("input").hasAttribute("required"))
    }
}
