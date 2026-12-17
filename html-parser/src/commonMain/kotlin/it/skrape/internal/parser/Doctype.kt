package it.skrape.internal.parser

import it.skrape.internal.parser.util.StringUtil
import it.skrape.internal.parser.nodes.Document.OutputSettings.Syntax
import it.skrape.internal.parser.nodes.Document.QuirksMode
import it.skrape.internal.parser.nodes.DocumentType

// The full input is already in memory. All DOCTYPE states stop at the first '>' or EOF.
// https://html.spec.whatwg.org/multipage/parsing.html#doctype-state
internal fun Token.Doctype.readFrom(reader: CharacterReader, syntax: Syntax) {
    if (!reader.skipSpace() && !reader.isEmpty() && !reader.matches('>')) {
        reader.report("missing-whitespace-before-doctype-name")
    }
    val rawName = reader.consumeMatching { it != '>' && !StringUtil.isWhitespace(it.code) }
    if (rawName.isNotEmpty()) {
        val normalized = rawName.replace(TokeniserState.NULL_CHAR, Tokeniser.REPLACEMENT_CHAR)
        name.set(if (syntax == Syntax.HTML) normalized.asciiLowercase() else normalized)
    }
    reader.skipSpace()
    forceQuirks = when {
        reader.isEmpty() -> {
            reader.report("eof-in-doctype")
            true
        }
        rawName.isEmpty() -> {
            reader.report("missing-doctype-name")
            true
        }
        else -> !readIdentifiers(reader)
    }

    // Ignore any bogus tail. A closed system ID followed by junk keeps its quirks flag.
    while (!reader.isEmpty() && !reader.matches('>')) reader.advance()
    if (reader.matches('>')) reader.advance()
}

private fun Token.Doctype.readIdentifiers(reader: CharacterReader): Boolean {
    if (reader.matches('>')) return true
    when {
        reader.matchDoctypeKeyword(DocumentType.PUBLIC_KEY) -> {
            pubSysKey = DocumentType.PUBLIC_KEY
            if (!readQuoted(reader, publicIdentifier)) return false
            val space = reader.skipSpace()
            if (reader.matches('>')) return true
            if (!space && reader.isQuote()) reader.report("missing-whitespace-between-doctype-public-and-system-identifiers")
        }
        reader.matchDoctypeKeyword(DocumentType.SYSTEM_KEY) -> pubSysKey = DocumentType.SYSTEM_KEY
        else -> {
            reader.report("invalid-character-sequence-after-doctype-name")
            return false
        }
    }
    if (!readQuoted(reader, systemIdentifier)) return false
    reader.skipSpace()
    if (reader.isEmpty()) {
        reader.report("eof-in-doctype")
        return false
    }
    if (!reader.matches('>')) reader.report("unexpected-character-after-doctype-system-identifier")
    return true
}

private fun CharacterReader.skipSpace(): Boolean {
    val start = offset
    while (StringUtil.isWhitespace(current().code)) advance()
    return offset > start
}

private fun CharacterReader.isQuote(): Boolean = matches('"') || matches('\'')

private fun Token.Doctype.readQuoted(reader: CharacterReader, target: TokenData): Boolean {
    val space = reader.skipSpace()
    val isPublic = target === publicIdentifier
    if (!reader.isQuote()) {
        reader.report(
            when {
                reader.isEmpty() -> "eof-in-doctype"
                reader.matches('>') -> if (isPublic) "missing-doctype-public-identifier" else "missing-doctype-system-identifier"
                isPublic -> "missing-quote-before-doctype-public-identifier"
                else -> "missing-quote-before-doctype-system-identifier"
            }
        )
        return false
    }
    if (!space) {
        if (isPublic) reader.report("missing-whitespace-after-doctype-public-keyword")
        else if (!publicIdentifier.hasData()) reader.report("missing-whitespace-after-doctype-system-keyword")
    }
    val quote = reader.consume()
    val value = reader.consumeMatching { it != quote && it != '>' }
        .replace(TokeniserState.NULL_CHAR, Tokeniser.REPLACEMENT_CHAR)
    target.set(value)
    if (!reader.matches(quote)) {
        reader.report(
            when {
                reader.isEmpty() -> "eof-in-doctype"
                isPublic -> "abrupt-doctype-public-identifier"
                else -> "abrupt-doctype-system-identifier"
            }
        )
        unclosedIdentifier = target
        return false
    }
    reader.advance()
    return true
}

internal fun Token.Doctype.toDocumentType(name: String = getName()): DocumentType {
    fun identifier(data: TokenData): String? {
        if (!data.hasData()) return null
        // Serialize a dangling opening quote as an empty pair.
        val value = data.value()
        return if (data === unclosedIdentifier && value.isEmpty()) null else value
    }
    return DocumentType(name, identifier(publicIdentifier), identifier(systemIdentifier)).also {
        it.setPubSysKey(pubSysKey)
    }
}

// https://html.spec.whatwg.org/multipage/parsing.html#the-initial-insertion-mode
internal fun Token.Doctype.documentMode(): QuirksMode {
    if (forceQuirks || getName() != "html") return QuirksMode.QUIRKS
    val systemId = getSystemIdentifier()
    if (systemId.asciiLowercase() == "http://www.ibm.com/data/dtd/v11/ibmxhtml1-transitional.dtd") {
        return QuirksMode.QUIRKS
    }
    val id = getPublicIdentifier().asciiLowercase()
    return when {
        id.isEmpty() -> QuirksMode.NO_QUIRKS
        id == "html" || id == "-//w3o//dtd w3 html strict 3.0//en//" || id == "-/w3c/dtd html 4.0 transitional/en" ->
            QuirksMode.QUIRKS
        id.startsWith("-//w3c//dtd html 4.01 frameset//") || id.startsWith("-//w3c//dtd html 4.01 transitional//") ->
            if (systemId.isEmpty()) QuirksMode.QUIRKS else QuirksMode.LIMITED_QUIRKS
        id.startsWith("-//w3c//dtd xhtml 1.0 frameset//") || id.startsWith("-//w3c//dtd xhtml 1.0 transitional//") ->
            QuirksMode.LIMITED_QUIRKS
        legacyPublicPrefixes.any { id.startsWith(it) } -> QuirksMode.QUIRKS
        else -> QuirksMode.NO_QUIRKS
    }
}

private val legacyPublicPrefixes = arrayOf(
    "+//silmaril//dtd html pro v0r11 19970101//",
    "-//as//dtd html 3.0 aswedit + extensions//",
    "-//advasoft ltd//dtd html 3.0 aswedit + extensions//",
    "-//ietf//dtd html 2.0 level 1//",
    "-//ietf//dtd html 2.0 level 2//",
    "-//ietf//dtd html 2.0 strict level 1//",
    "-//ietf//dtd html 2.0 strict level 2//",
    "-//ietf//dtd html 2.0 strict//",
    "-//ietf//dtd html 2.0//",
    "-//ietf//dtd html 2.1e//",
    "-//ietf//dtd html 3.0//",
    "-//ietf//dtd html 3.2 final//",
    "-//ietf//dtd html 3.2//",
    "-//ietf//dtd html 3//",
    "-//ietf//dtd html level 0//",
    "-//ietf//dtd html level 1//",
    "-//ietf//dtd html level 2//",
    "-//ietf//dtd html level 3//",
    "-//ietf//dtd html strict level 0//",
    "-//ietf//dtd html strict level 1//",
    "-//ietf//dtd html strict level 2//",
    "-//ietf//dtd html strict level 3//",
    "-//ietf//dtd html strict//",
    "-//ietf//dtd html//",
    "-//metrius//dtd metrius presentational//",
    "-//microsoft//dtd internet explorer 2.0 html strict//",
    "-//microsoft//dtd internet explorer 2.0 html//",
    "-//microsoft//dtd internet explorer 2.0 tables//",
    "-//microsoft//dtd internet explorer 3.0 html strict//",
    "-//microsoft//dtd internet explorer 3.0 html//",
    "-//microsoft//dtd internet explorer 3.0 tables//",
    "-//netscape comm. corp.//dtd html//",
    "-//netscape comm. corp.//dtd strict html//",
    "-//o'reilly and associates//dtd html 2.0//",
    "-//o'reilly and associates//dtd html extended 1.0//",
    "-//o'reilly and associates//dtd html extended relaxed 1.0//",
    "-//sq//dtd html 2.0 hotmetal + extensions//",
    "-//softquad software//dtd hotmetal pro 6.0::19990601::extensions to html 4.0//",
    "-//softquad//dtd hotmetal pro 4.0::19971010::extensions to html 4.0//",
    "-//spyglass//dtd html 2.0 extended//",
    "-//sun microsystems corp.//dtd hotjava html//",
    "-//sun microsystems corp.//dtd hotjava strict html//",
    "-//w3c//dtd html 3 1995-03-24//",
    "-//w3c//dtd html 3.2 draft//",
    "-//w3c//dtd html 3.2 final//",
    "-//w3c//dtd html 3.2//",
    "-//w3c//dtd html 3.2s draft//",
    "-//w3c//dtd html 4.0 frameset//",
    "-//w3c//dtd html 4.0 transitional//",
    "-//w3c//dtd html experimental 19960712//",
    "-//w3c//dtd html experimental 970421//",
    "-//w3c//dtd w3 html//",
    "-//w3o//dtd w3 html 3.0//",
    "-//webtechs//dtd mozilla html 2.0//",
    "-//webtechs//dtd mozilla html//",
)
