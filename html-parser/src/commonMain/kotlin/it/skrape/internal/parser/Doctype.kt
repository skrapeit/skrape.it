package it.skrape.internal.parser

import it.skrape.internal.parser.nodes.Document.OutputSettings.Syntax
import it.skrape.internal.parser.nodes.DocumentType
import it.skrape.internal.parser.util.StringUtil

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

private fun Token.Doctype.readIdentifiers(reader: CharacterReader): Boolean = when {
    reader.matches('>') -> true
    reader.matchDoctypeKeyword(DocumentType.PUBLIC_KEY) -> {
        pubSysKey = DocumentType.PUBLIC_KEY
        readQuoted(reader, publicIdentifier) && readOptionalSystemId(reader)
    }
    reader.matchDoctypeKeyword(DocumentType.SYSTEM_KEY) -> {
        pubSysKey = DocumentType.SYSTEM_KEY
        readSystemId(reader)
    }
    else -> {
        reader.report("invalid-character-sequence-after-doctype-name")
        false
    }
}

private fun Token.Doctype.readOptionalSystemId(reader: CharacterReader): Boolean {
    val space = reader.skipSpace()
    if (reader.matches('>')) return true
    if (!space && reader.isQuote()) {
        reader.report("missing-whitespace-between-doctype-public-and-system-identifiers")
    }
    return readSystemId(reader)
}

private fun Token.Doctype.readSystemId(reader: CharacterReader): Boolean {
    if (!readQuoted(reader, systemIdentifier)) return false
    reader.skipSpace()
    when {
        reader.isEmpty() -> reader.report("eof-in-doctype")
        !reader.matches('>') -> reader.report("unexpected-character-after-doctype-system-identifier")
    }
    return !reader.isEmpty()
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
    val kind = if (isPublic) "public" else "system"
    if (!reader.isQuote()) {
        val error = when {
            reader.isEmpty() -> "eof-in-doctype"
            reader.matches('>') -> "missing-doctype-$kind-identifier"
            else -> "missing-quote-before-doctype-$kind-identifier"
        }
        reader.report(error)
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
    val closed = reader.matches(quote)
    if (closed) {
        reader.advance()
    } else {
        reader.report(if (reader.isEmpty()) "eof-in-doctype" else "abrupt-doctype-$kind-identifier")
        unclosedIdentifier = target
    }
    return closed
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
