package it.skrape.selects

import kotlin.test.Test
import kotlin.test.assertEquals

class CssSelectorTest {

    @Test
    fun canCalculateSelectorFromRawCssSelectorParam() {
        val cssSelector = CssSelector(
            rawCssSelector = "#foo.bar",
        ).toCssSelector
        assertEquals("#foo.bar", cssSelector)
    }

    @Test
    fun canCalculateSelectorFromRawCssSelectorParamWithSpaces() {
        val cssSelector = CssSelector(
            rawCssSelector = "div #foo.bar",
        ).toCssSelector
        assertEquals("div #foo.bar", cssSelector)
    }

    @Test
    fun canCalculateClassSelectorFromElement() {
        val cssSelector = CssSelector(
            withClass = "foo",
        ).toCssSelector
        assertEquals(".foo", cssSelector)
    }

    @Test
    fun canCalculateListOfClassesSelectorFromElement() {
        val cssSelector = CssSelector(
            withClass = "foo" and "bar",
        ).toCssSelector
        assertEquals(".foo.bar", cssSelector)
    }

    @Test
    fun whitespacesInClassNamesWillBeKicked() {
        val cssSelector = CssSelector(
            withClass = "   foobar " and " foo " and " bar ",
        ).toCssSelector
        assertEquals(".foobar.foo.bar", cssSelector)
    }

    @Test
    fun canCalculateSelectorAndBeRelaxedOnMissleadingSpaces() {
        val cssSelector = CssSelector(
            rawCssSelector = "   div.foo span   ",
            withClass = "   foobar " and " foo " and " bar ",
            withAttribute = "   foooo " to "  bar   ",
            withAttributes = "fizz" to "buzz" and Pair("skrape", "it"),
            withAttributeKeys = listOf("key1", "key2"),
        ).toCssSelector
        assertEquals(
            "div.foo span.foobar.foo.bar['key1']['key2'][foooo='  bar   '][fizz='buzz'][skrape='it']",
            cssSelector,
        )
    }

    @Test
    fun canCalculateIdSelectorFromElement() {
        val cssSelector = CssSelector(
            withId = "foo",
        ).toCssSelector
        assertEquals("#foo", cssSelector)
    }

    @Test
    fun whitespacesInIdWillBeKicked() {
        val cssSelector = CssSelector(
            withId = " f o o  ",
        ).toCssSelector
        assertEquals("#foo", cssSelector)
    }

    @Test
    fun canCalculateAttributeKeySelectorFromElement() {
        val cssSelector = CssSelector(
            withAttributeKey = "foo",
        ).toCssSelector
        assertEquals("[foo]", cssSelector)
    }

    @Test
    fun removesWhitespaceFromStandaloneAttributeKey() {
        val cssSelector = CssSelector(
            withAttributeKey = " f o o  ",
        ).toCssSelector
        assertEquals("[foo]", cssSelector)
    }

    @Test
    fun canCalculateAttributeSelectorFromElement() {
        val cssSelector = CssSelector(
            withAttribute = "foo" to "bar",
        ).toCssSelector
        assertEquals("[foo='bar']", cssSelector)
    }

    @Test
    fun canCalculateAttributeSelectorWithAttributeValueContainingWhitespaces() {
        val cssSelector = CssSelector(
            withAttribute = "foo" to " bar foobar  ",
        ).toCssSelector
        assertEquals("[foo=' bar foobar  ']", cssSelector)
    }

    @Test
    fun whitespacesInAttributeKeyWillBeKicked() {
        val cssSelector = CssSelector(
            withAttribute = "   f o o  " to "bar",
        ).toCssSelector
        assertEquals("[foo='bar']", cssSelector)
    }

    @Test
    fun canCalculateCombinationOfIdAndClassSelectorFromElement() {
        val cssSelector = CssSelector(
            withClass = "bar",
            withId = "foo",
        ).toCssSelector
        assertEquals("#foo.bar", cssSelector)
    }

    @Test
    fun canCalculateCombinationOfIdAndAttributeKeySelectorFromElement() {
        val cssSelector = CssSelector(
            withAttributeKey = "bar",
            withId = "foo",
        ).toCssSelector
        assertEquals("#foo[bar]", cssSelector)
    }

    @Test
    fun canCalculateCombinationOfIdAndAttributeSelectorFromElement() {
        val cssSelector = CssSelector(
            withAttribute = "foo" to "bar",
            withId = "foobar",
        ).toCssSelector
        assertEquals("#foobar[foo='bar']", cssSelector)
    }

    @Test
    fun canCalculateCombinationOfAttributeAndClassSelectorFromElement() {
        val cssSelector = CssSelector(
            withClass = "foobar",
            withAttribute = "foo" to "bar",
        ).toCssSelector
        assertEquals(".foobar[foo='bar']", cssSelector)
    }

    @Test
    fun canCalculateCombinationOfAttributeAndAttributeKeySelectorFromElement() {
        val cssSelector = CssSelector(
            withAttributeKey = "foobar",
            withAttribute = "foo" to "bar",
        ).toCssSelector
        assertEquals("[foobar][foo='bar']", cssSelector)
    }

    @Test
    fun canCalculateCombinationOfIdAttributeKeyAndClassSelectorFromElement() {
        val cssSelector = CssSelector(
            withId = "foobar",
            withAttributeKey = "foo",
            withClass = "bar",
        ).toCssSelector
        assertEquals("#foobar.bar[foo]", cssSelector)
    }

    @Test
    fun canCalculateCombinationOfIdAttributeAndAttributeKeySelectorFromElement() {
        val cssSelector = CssSelector(
            withId = "fb",
            withAttributeKey = "foobar",
            withAttribute = "foo" to "bar",
        ).toCssSelector
        assertEquals("#fb[foobar][foo='bar']", cssSelector)
    }

    @Test
    fun canCalculateCombinationOfIdAttributeAndClassSelectorFromElement() {
        val cssSelector = CssSelector(
            withId = "fb",
            withClass = "foobar",
            withAttribute = "foo" to "bar",
        ).toCssSelector
        assertEquals("#fb.foobar[foo='bar']", cssSelector)
    }

    @Test
    fun canCalculateCombinationOfAttributeKeyAndClassSelectorFromElement() {
        val cssSelector = CssSelector(
            withAttributeKey = "foo",
            withClass = "bar",
        ).toCssSelector
        assertEquals(".bar[foo]", cssSelector)
    }

    @Test
    fun canCalculateComplexCssSelectorFromElement() {
        val cssSelector = CssSelector(
            rawCssSelector = "div span a",
            withClass = "bar",
            withId = "foo",
            withAttributeKey = "foobar",
            withAttribute = "fizz" to "buzz",
        ).toCssSelector
        assertEquals("div span a#foo.bar[foobar][fizz='buzz']", cssSelector)
    }

    @Test
    fun parameterSelectorWillBeMergedWithElementSelector() {
        val cssSelector = CssSelector(
            withClass = "bar",
            rawCssSelector = "foo",
        ).toCssSelector
        assertEquals("foo.bar", cssSelector)
    }

    @Test
    fun tostringImplementationReturnsCalculatedCssSelector() {
        val cssSelector = "${
            CssSelector(
                rawCssSelector = "div span a",
                withClass = "bar",
                withId = "foo",
                withAttributeKey = "foobar",
                withAttribute = "fizz" to "buzz",
            )
        }"
        assertEquals("div span a#foo.bar[foobar][fizz='buzz']", cssSelector)
    }
}
