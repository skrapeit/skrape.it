package it.skrape.selects

import it.skrape.core.htmlDocument
import it.skrape.core.xmlDocument
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CssSelectorTest {
    private val page = htmlDocument("")

    @Test
    fun matchesAttributeValuesExactlyRegardlessOfQuoting() {
        for (value in listOf("A", "A'z", "A\"z", "A'\"z", "A\\z", " A ", "A.*[x]")) {
            val encoded = value.replace("\"", "&quot;")
            val doc = htmlDocument(
                """<i data-id="${encoded.lowercase()}">lower</i><i data-id="$encoded">upper</i>""",
            )
            doc.selection("i") {
                withAttribute("DATA-ID", value)
                assertEquals(listOf("upper"), eachText, value)
                assertEquals("upper", findFirst().text, value)
            }
        }
    }

    @Test
    fun distinguishesEmptyMissingAndLineTerminatedAttributeValues() {
        val doc = htmlDocument("<i>missing</i><i k=''>empty</i><i k='&#10;'>newline</i><i k='A&#10;'>padded</i>")
        fun matches(value: String) = doc.selection("i") {
            withAttribute("k", value)
            eachText
        }
        assertEquals(listOf("empty"), matches(""))
        assertEquals(emptyList(), matches("A"))
        assertEquals(listOf("padded"), matches("A\n"))
        doc.selection("i") {
            withAttribute("k")
            assertEquals(listOf("empty", "newline", "padded"), eachText)
        }
    }

    @Test
    fun appliesRepeatedLiteralConditionsToEveryBranchBeforeDescending() {
        val doc = htmlDocument(
            "<i id='A' k='x'><b>one</b></i><i id='a' k='x'><b>two</b></i><p id='A' k='X'><b>three</b></p>",
        )
        val matches = doc.selection("i, p") {
            withAttribute("id", "A")
            withAttribute("k", "x")
            "b" { eachText }
        }
        assertEquals(listOf("one"), matches)
    }

    @Test
    fun keepsRawCssEqualityAndXmlAttributeNamesIndependentOfLiteralFilters() {
        val input = "<r><i Key='A'>upper</i><i Key='a'>lower</i><i key='A'>other</i></r>"
        val doc = xmlDocument(input)
        doc.selection("i") {
            withAttribute("Key", "A")
            assertEquals(listOf("upper"), eachText)
        }
        assertEquals(listOf("upper", "lower"), doc.findAll("i[Key=A]").eachText)
        assertEquals(3, htmlDocument(input).findAll("i[key=A]").size)
    }

    @Test
    fun filtersAccumulateOnTheSameElementAndPreserveNestedSelectors() {
        val doc = htmlDocument(
            """
            <div class="book featured sale" data-id lang="de" title="Joe's"><b>One</b></div>
            <div class="book featured sale" lang="de" title="Joe's"><b>No id</b></div>
            <div class="book featured" data-id lang="de" title="Joe's"><b>No sale</b></div>
            <div class="book featured sale" data-id lang="en" title="Joe's"><b>English</b></div>
            """.trimIndent(),
        )
        val names = doc.selection("div") {
            withClass("book", "featured")
            withAttribute("data-id")
            withClass("sale")
            withAttribute("lang", "de")
            withAttribute("title", "Joe's")
            "b" { eachText }
        }
        assertEquals(listOf("One"), names)
    }

    @Test
    fun matchesLiteralCssPunctuationAndRejectsMalformedConditions() {
        val doc = htmlDocument("""<i class="a.b x:y" title="O'Reilly &quot;A&quot; [x]">Yes</i><i>No</i>""")
        doc.selection("i") {
            withClass("a.b", "x:y")
            withAttribute("title", """O'Reilly "A" [x]""")
            assertEquals("Yes", findSingle().text)
        }
        assertFailsWith<IllegalArgumentException> { doc.selection("i") { withClass("book featured") } }
        assertFailsWith<IllegalArgumentException> { doc.selection("i") { withClass("") } }
        assertFailsWith<IllegalArgumentException> { doc.selection("i") { withAttribute("id], p[hidden") } }
    }
    @Test
    fun generatedIdentifiersRoundTripThroughTheSelectorEngine() {
        for (id in listOf("-", "-5th", "123", "one:two", "größer", "a.b")) {
            val doc = htmlDocument("<i id='$id'>OK</i>")
            val selector = doc.findSingle("i").toCssSelector
            assertEquals("OK", doc.findSingle(selector).text)
            assertEquals("OK", doc.selection("i") {
                withId = id
                text
            })
        }
    }

    @Test
    fun matchingASelectorPatternToleratesFrameworkAttributesOnOtherNodes() {
        val page = htmlDocument(
            """<div [class.active]="test" *ngIf="foo"></div><b class="one&nbsp;word"></b><div id="last">ok</div>""",
        )
        assertEquals("ok", page.findBySelectorMatching(Regex("div#last")).single().text)
    }

    @Test
    fun canCalculateSelectorFromRawCssSelectorParam() {
        val cssSelector = page.selection("#foo.bar") {
            toCssSelector
        }
        assertEquals("#foo.bar", cssSelector)
    }

    @Test
    fun canCalculateSelectorFromRawCssSelectorParamWithSpaces() {
        val cssSelector = page.selection("div #foo.bar") {
            toCssSelector
        }
        assertEquals("div #foo.bar", cssSelector)
    }

    @Test
    fun canCalculateClassSelectorFromElement() {
        val cssSelector = page.selection("") {
            withClass("foo")
            toCssSelector
        }
        assertEquals(".foo", cssSelector)
    }

    @Test
    fun canCalculateListOfClassesSelectorFromElement() {
        val cssSelector = page.selection("") {
            withClass("foo", "bar")
            toCssSelector
        }
        assertEquals(".foo.bar", cssSelector)
    }

    @Test
    fun whitespacesInClassNamesWillBeKicked() {
        val cssSelector = page.selection("") {
            withClass("   foobar ", " foo ", " bar ")
            toCssSelector
        }
        assertEquals(".foobar.foo.bar", cssSelector)
    }

    @Test
    fun canCalculateSelectorAndBeRelaxedOnMissleadingSpaces() {
        val cssSelector = page.selection("   div.foo span   ") {
            withClass("   foobar ", " foo ", " bar ")
            withAttribute("key1")
            withAttribute("key2")
            withAttribute("   foooo ", "  bar   ")
            withAttribute("fizz", "buzz")
            withAttribute("skrape", "it")
            toCssSelector
        }
        assertEquals(
            "div.foo span.foobar.foo.bar[key1][key2][foooo='  bar   '][fizz='buzz'][skrape='it']",
            cssSelector,
        )
    }

    @Test
    fun canCalculateIdSelectorFromElement() {
        val cssSelector = page.selection("") {
            withId = "foo"
            toCssSelector
        }
        assertEquals("#foo", cssSelector)
    }

    @Test
    fun whitespacesInIdWillBeKicked() {
        val cssSelector = page.selection("") {
            withId = " f o o  "
            toCssSelector
        }
        assertEquals("#foo", cssSelector)
    }

    @Test
    fun canCalculateAttributeKeySelectorFromElement() {
        val cssSelector = page.selection("") {
            withAttribute("foo")
            toCssSelector
        }
        assertEquals("[foo]", cssSelector)
    }

    @Test
    fun trimsStandaloneAttributeKeys() {
        val cssSelector = page.selection("") {
            withAttribute(" foo  ")
            toCssSelector
        }
        assertEquals("[foo]", cssSelector)
    }

    @Test
    fun canCalculateAttributeSelectorFromElement() {
        val cssSelector = page.selection("") {
            withAttribute("foo", "bar")
            toCssSelector
        }
        assertEquals("[foo='bar']", cssSelector)
    }

    @Test
    fun canCalculateAttributeSelectorWithAttributeValueContainingWhitespaces() {
        val cssSelector = page.selection("") {
            withAttribute("foo", " bar foobar  ")
            toCssSelector
        }
        assertEquals("[foo=' bar foobar  ']", cssSelector)
    }

    @Test
    fun trimsAttributeNames() {
        val cssSelector = page.selection("") {
            withAttribute("   foo  ", "bar")
            toCssSelector
        }
        assertEquals("[foo='bar']", cssSelector)
    }

    @Test
    fun canCalculateCombinationOfIdAndClassSelectorFromElement() {
        val cssSelector = page.selection("") {
            withId = "foo"
            withClass("bar")
            toCssSelector
        }
        assertEquals("#foo.bar", cssSelector)
    }

    @Test
    fun canCalculateCombinationOfIdAndAttributeKeySelectorFromElement() {
        val cssSelector = page.selection("") {
            withId = "foo"
            withAttribute("bar")
            toCssSelector
        }
        assertEquals("#foo[bar]", cssSelector)
    }

    @Test
    fun canCalculateCombinationOfIdAndAttributeSelectorFromElement() {
        val cssSelector = page.selection("") {
            withId = "foobar"
            withAttribute("foo", "bar")
            toCssSelector
        }
        assertEquals("#foobar[foo='bar']", cssSelector)
    }

    @Test
    fun canCalculateCombinationOfAttributeAndClassSelectorFromElement() {
        val cssSelector = page.selection("") {
            withClass("foobar")
            withAttribute("foo", "bar")
            toCssSelector
        }
        assertEquals(".foobar[foo='bar']", cssSelector)
    }

    @Test
    fun canCalculateCombinationOfAttributeAndAttributeKeySelectorFromElement() {
        val cssSelector = page.selection("") {
            withAttribute("foobar")
            withAttribute("foo", "bar")
            toCssSelector
        }
        assertEquals("[foobar][foo='bar']", cssSelector)
    }

    @Test
    fun canCalculateCombinationOfIdAttributeKeyAndClassSelectorFromElement() {
        val cssSelector = page.selection("") {
            withId = "foobar"
            withClass("bar")
            withAttribute("foo")
            toCssSelector
        }
        assertEquals("#foobar.bar[foo]", cssSelector)
    }

    @Test
    fun canCalculateCombinationOfIdAttributeAndAttributeKeySelectorFromElement() {
        val cssSelector = page.selection("") {
            withId = "fb"
            withAttribute("foobar")
            withAttribute("foo", "bar")
            toCssSelector
        }
        assertEquals("#fb[foobar][foo='bar']", cssSelector)
    }

    @Test
    fun canCalculateCombinationOfIdAttributeAndClassSelectorFromElement() {
        val cssSelector = page.selection("") {
            withId = "fb"
            withClass("foobar")
            withAttribute("foo", "bar")
            toCssSelector
        }
        assertEquals("#fb.foobar[foo='bar']", cssSelector)
    }

    @Test
    fun canCalculateCombinationOfAttributeKeyAndClassSelectorFromElement() {
        val cssSelector = page.selection("") {
            withClass("bar")
            withAttribute("foo")
            toCssSelector
        }
        assertEquals(".bar[foo]", cssSelector)
    }

    @Test
    fun canCalculateComplexCssSelectorFromElement() {
        val cssSelector = page.selection("div span a") {
            withId = "foo"
            withClass("bar")
            withAttribute("foobar")
            withAttribute("fizz", "buzz")
            toCssSelector
        }
        assertEquals("div span a#foo.bar[foobar][fizz='buzz']", cssSelector)
    }

    @Test
    fun parameterSelectorWillBeMergedWithElementSelector() {
        val cssSelector = page.selection("foo") {
            withClass("bar")
            toCssSelector
        }
        assertEquals("foo.bar", cssSelector)
    }

    @Test
    fun toStringReturnsCalculatedCssSelector() {
        page.selection("div span a") {
            withId = "foo"
            withClass("bar")
            withAttribute("foobar")
            withAttribute("fizz", "buzz")
            assertEquals("div span a#foo.bar[foobar][fizz='buzz']", toString())
        }
    }
}
