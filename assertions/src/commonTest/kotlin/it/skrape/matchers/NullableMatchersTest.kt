package it.skrape.matchers

import it.skrape.core.htmlDocument
import it.skrape.fetcher.SkrapeResponse
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class NullableMatchersTest {
    private val doc = htmlDocument("""<a href="" title="null"></a><a></a>""")

    @Test
    fun containmentRequiresTextEvenForANegatedMatch() {
        val missing = doc.findLast("a").attribute("title")
        val failure = assertFailsWith<AssertionError> { missing toContain "null" }
        assertContains(failure.message.orEmpty(), "missing")
        assertContains(failure.message.orEmpty(), "\"null\"")
        assertFailsWith<AssertionError> { missing toContain "" }
        assertFailsWith<AssertionError> { missing toNotContain "something" }
        assertEquals("null", doc.findFirst("a").attribute("title") toContain "null")
        assertEquals("", doc.findFirst("a").attribute("href") toNotContain "null")
        assertFailsWith<AssertionError> { "" toContain "value" }
    }

    @Test
    fun nullableEqualityDistinguishesLiteralNullAndEmptyStrings() {
        val missing: String? = null
        assertNull(missing toBe null)
        assertNull(missing toBeNot "")
        val error = assertFailsWith<AssertionError> { "null" toBe null }
        assertContains(error.message.orEmpty(), "\"null\"")
        assertContains(error.message.orEmpty(), "missing")
    }

    @Test
    fun numericMatchersDescribeTheExpectedShape() {
        val missing: String? = null
        val absent = assertFailsWith<AssertionError> { missing.isDecimal }
        assertContains(absent.message.orEmpty(), "missing")
        val invalid = assertFailsWith<AssertionError> { "abc".isInteger }
        assertEquals("Expected an integer, found \"abc\"", invalid.message)
    }

    @Test
    fun allMediaTypeChecksRequireAContentTypeHeader() {
        val response = SkrapeResponse(
            body = "",
            status = SkrapeResponse.Status(204, "No Content"),
            contentType = null,
            headers = emptyMap(),
            cookies = emptyList(),
        )
        val failure = assertFailsWith<AssertionError> { response.contentType toBe ContentType.TEXT_HTML }
        assertContains(failure.message.orEmpty(), "Content-Type")
        assertContains(failure.message.orEmpty(), "text/html")
        assertContains(failure.message.orEmpty(), "missing")
        assertFailsWith<AssertionError> { response.contentType toBeNot ContentType.TEXT_HTML }
        assertFailsWith<AssertionError> { response.contentType toContain ContentType.TEXT_HTML }
    }

    @Test
    fun checksRealHeaderValuesWithCaseWhitespaceAndParameters() {
        val header = "Text/HTML; Charset=UTF-8"
        assertEquals(header, header toBe ContentType.TEXT_HTML_UTF8)
        assertEquals(header, header toContain ContentType.TEXT_HTML)
        assertEquals(header, header toBeNot ContentType.APPLICATION_JSON)
        assertFailsWith<AssertionError> { header toBe ContentType.TEXT_HTML }
        assertFailsWith<AssertionError> { "" toContain ContentType.TEXT_HTML }
        assertFailsWith<AssertionError> { "" toBe ContentType.TEXT_HTML }
        assertEquals("", "" toBeNot ContentType.TEXT_HTML)
    }

    @Test
    fun presenceErrorsReportCountsWithoutInventingASelector() {
        val failure = assertFailsWith<AssertionError> { doc.findAll("a") toBePresentTimes 3 }
        assertContains(failure.message.orEmpty(), "3")
        assertContains(failure.message.orEmpty(), "found 2")
        val empty = assertFailsWith<AssertionError> { doc.findFirstOrNull("img").toBePresent }
        assertContains(empty.message.orEmpty(), "empty")
        doc.findAll("img").toBeNotPresent
    }

    @Test
    fun numericMatchersAgreeAboutNegativeDecimalsAndMultilineText() {
        assertEquals("-2.5", "-2.5".isNumeric.isDecimal)
        assertEquals("-2", "-2".isInteger)
        assertEquals("one\n4\ntwo", "one\n4\ntwo".containsNumeric)
        assertFailsWith<AssertionError> { "one\ntwo".containsNumeric }
        assertFailsWith<AssertionError> { "--2.5".isDecimal }
        assertFailsWith<AssertionError> { "2.5x".isDecimal }
    }
}
