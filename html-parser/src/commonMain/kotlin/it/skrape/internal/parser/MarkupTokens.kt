package it.skrape.internal.parser

import it.skrape.internal.parser.nodes.Document.OutputSettings.Syntax
import it.skrape.internal.parser.util.StringUtil

internal fun Tokeniser.matchesTagStart(): Boolean =
    if (syntax == Syntax.XML) reader.matchesXmlNameStart() else reader.matchesAsciiAlpha()

internal fun Tokeniser.emitTagPending() {
    tagPending.finaliseTag()
    if (reader.diagnostics != null && tagPending is Token.EndTag) {
        if (tagPending.attributes != null) reader.report("end-tag-with-attributes", -1)
        if (tagPending.selfClosing) reader.report("end-tag-with-trailing-solidus", -1)
    }
    emit(tagPending)
}

// https://html.spec.whatwg.org/multipage/parsing.html#processing-instruction-open-state
internal fun Tokeniser.readProcessingInstruction() {
    reader.advance() // '?'
    transition(TokeniserState.Data)
    val target = if (reader.matchesAsciiAlpha() || reader.matches('_')) {
        reader.consumeMatching { StringUtil.isAsciiLetter(it) || StringUtil.isDigit(it) || it == '-' || it == '_' }
    } else {
        ""
    }
    if (reader.isEmpty()) return reader.report("eof-in-processing-instruction")
    val error = targetError(target, reader.current())
    if (error == null) {
        readInstructionData(target)
    } else {
        reader.report(error)
        commentPending.reset()
        commentPending.append('?').append(target)
        transition(TokeniserState.BogusComment)
    }
}

private fun targetError(target: String, next: Char): String? = when {
    target.isEmpty() -> "invalid-first-character-of-processing-instruction-target"
    target.equals("xml", true) || target.equals("xml-stylesheet", true) ->
        "disallowed-processing-instruction-target"
    next == '?' || next == '>' || StringUtil.isWhitespace(next.code) -> null
    else -> "invalid-processing-instruction-target"
}

private fun Tokeniser.readInstructionData(target: String) {
    val targetEnd = reader.offset
    while (StringUtil.isWhitespace(reader.current().code)) reader.advance()
    val data = reader.consumeTo('>')
    if (reader.isEmpty()) return reader.report("eof-in-processing-instruction", targetEnd - reader.offset)
    reader.advance()
    emit(Token.ProcessingInstruction(target, data.removeSuffix("?")))
}
