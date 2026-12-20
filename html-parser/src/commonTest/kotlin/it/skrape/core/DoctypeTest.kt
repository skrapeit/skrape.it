package it.skrape.core

import it.skrape.internal.parser.HtmlTreeBuilder
import it.skrape.internal.parser.Parser
import it.skrape.internal.parser.Token
import it.skrape.internal.parser.nodes.Document.QuirksMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class DoctypeTest {
    @Test
    fun keepsFirstLetterAndFoldsOnlyAsciiInHtmlNames() {
        val token = readDoctype("<!DoCtYpEÄBC>")
        assertEquals("Äbc", token.getName())
        assertFalse(token.forceQuirks)
        assertTrue(htmlDocument("<!DOCTYPEhtml>Hello").outerHtml.startsWith("<!doctype html>"))
        assertTrue(xmlDocument("<!DOCTYPE MyRoot SYSTEM 'My.dtd'><MyRoot/>").outerHtml.contains("MyRoot SYSTEM"))
    }

    @Test
    fun missingNameDoesNotSwallowTheFollowingText() {
        assertTrue(readDoctype("<!DOCTYPE >").forceQuirks)
        assertEquals("Hello", htmlDocument("<!DOCTYPE >Hello").text)
        assertEquals("Hello", htmlDocument("<!DOCTYPEhtml>Hello").text)
    }

    @Test
    fun distinguishesEmptyAndMissingIdentifiers() {
        val empty = readDoctype("""<!DOCTYPE html PUBLIC''"">""")
        assertTrue(empty.publicIdentifier.hasData())
        assertTrue(empty.systemIdentifier.hasData())
        assertEquals("", empty.getPublicIdentifier())
        assertEquals("", empty.getSystemIdentifier())
        assertFalse(empty.forceQuirks)

        val missing = readDoctype("<!DOCTYPE html SYSTEM ''>")
        assertFalse(missing.publicIdentifier.hasData())
        assertTrue(missing.systemIdentifier.hasData())
        assertFalse(missing.forceQuirks)
    }

    @Test
    fun keepsQuotedEmptyIdentifiersWhenSerializing() {
        val html = htmlDocument("<!DOCTYPE html PUBLIC '' ''>")
        assertTrue(html.outerHtml.startsWith("""<!DOCTYPE html PUBLIC "" "">"""), html.outerHtml)
        val incomplete = htmlDocument("<!DOCTYPE html PUBLIC 'value' '")
        assertTrue(incomplete.outerHtml.startsWith("""<!DOCTYPE html PUBLIC "value">"""), incomplete.outerHtml)
        val xml = xmlDocument("<!DOCTYPE MyRoot SYSTEM ''><MyRoot/>")
        assertTrue(xml.outerHtml.contains("""<!DOCTYPE MyRoot SYSTEM "">"""), xml.outerHtml)
    }

    @Test
    fun recoversFromInvalidOrUnterminatedIdentifiers() {
        assertTrue(readDoctype("<!DOCTYPE html SYSTEM'").forceQuirks)
        assertTrue(readDoctype("<!DOCTYPE html ſYSTEM 'not-ascii'>").forceQuirks)
        assertTrue(readDoctype("<!DOCTYPE html SYSTEM 'ok'  ").forceQuirks)
        assertTrue(readDoctype("<!DOCTYPE html PUBLIC 'value>").forceQuirks)
        assertFalse(readDoctype("<!DOCTYPE html SYSTEM 'ok' garbage>").forceQuirks)
        assertEquals("next", htmlDocument("<!DOCTYPE html SYSTEM!broken><p>next</p>").text)
        assertEquals("x\uFFFDy", readDoctype("<!DOCTYPE html PUBLIC 'x\u0000y'>").getPublicIdentifier())
    }

    @Test
    fun preservesIdentifierCaseAndNormalizesHtmlLineEndings() {
        val token = readDoctype("<!DOCTYPE HTML PUBLIC 'Ab\r\nCd' 'X\rY'>")
        assertEquals("Ab\nCd", token.getPublicIdentifier())
        assertEquals("X\nY", token.getSystemIdentifier())
    }

    @Test
    fun setsTheDocumentModeForLegacyIds() {
        val transitional = "-//W3C//DTD HTML 4.01 Transitional//EN"
        assertEquals(QuirksMode.QUIRKS, mode("PUBLIC '$transitional'"))
        assertEquals(QuirksMode.QUIRKS, mode("PUBLIC '$transitional' ''"))
        assertEquals(QuirksMode.LIMITED_QUIRKS, mode("PUBLIC '$transitional' 'legacy.dtd'"))
        assertEquals(QuirksMode.LIMITED_QUIRKS, mode("PUBLIC '-//W3C//DTD XHTML 1.0 Frameset//EN'"))
        assertEquals(QuirksMode.QUIRKS, mode("PUBLIC '-//w3c//dtd html 3.2//EN'"))
        assertEquals(QuirksMode.QUIRKS, mode("SYSTEM 'http://www.ibm.com/data/dtd/v11/ibmxhtml1-transitional.dtd'"))
        assertEquals(QuirksMode.NO_QUIRKS, mode("SYSTEM 'about:legacy-compat'"))
        assertEquals(QuirksMode.NO_QUIRKS, mode("PUBLIC '-//W3C//DTD HTML 4.01//EN'"))
    }

    @Test
    fun discardsLeadingHtmlWhitespaceBeforeTheRoot() {
        assertEquals("  x", htmlDocument("<!doctype html>\r\n<html><body>  x</body></html>").wholeText)
        assertEquals("]>", htmlDocument("<!DOCTYPE root [ <!-- example -->\n]>").findFirst("body").wholeText)
    }

    private fun mode(ids: String): QuirksMode = Parser.htmlParser().parseInput("<!DOCTYPE html $ids>", "").quirksMode

    private fun readDoctype(input: String): Token.Doctype {
        val builder = HtmlTreeBuilder()
        builder.initialiseParse(input, "", Parser(builder))
        return try {
            assertIs<Token.Doctype>(builder.tokeniser.read())
        } finally {
            builder.completeParse()
        }
    }
}
