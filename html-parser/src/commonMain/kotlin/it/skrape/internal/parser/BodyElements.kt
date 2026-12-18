package it.skrape.internal.parser

import it.skrape.internal.parser.HtmlTreeBuilderState.*
import it.skrape.internal.parser.HtmlTreeBuilderState.Companion.handleTextState
import it.skrape.internal.parser.nodes.*

internal fun HtmlTreeBuilder.startBlockOrInline(tag: Token.StartTag, name: String): Boolean = when (name) {
    "table" -> startTable(tag)
    "hr" -> {
        closeParagraph()
        if (inScope("select")) generateImpliedEndTags()
        insertEmptyElementFor(tag)
        framesetOk = false
        true
    }
    "image" -> if (getFromStack("svg") == null) process(tag.rename("img")) else insertRegular(tag)
    "math", "svg" -> {
        reconstructFormattingElements()
        val namespace = if (name == "math") Parser.NAMESPACE_MATHML else Parser.NAMESPACE_SVG
        insertForeignElementFor(tag, namespace)
        true
    }
    in Constants.Headings -> {
        closeParagraph()
        if (currentElement().normalName() in Constants.Headings) pop()
        insertRegular(tag)
    }
    "pre", "listing" -> {
        closeParagraph()
        insertElementFor(tag)
        ignoreNextLineFeed()
        framesetOk = false
        true
    }
    "rb", "rtc", "rp", "rt" -> startRuby(tag, name)
    "area", "br", "embed", "img", "keygen", "wbr" -> {
        reconstructFormattingElements()
        insertEmptyElementFor(tag)
        framesetOk = false
        true
    }
    else -> startOther(tag, name)
}

private fun HtmlTreeBuilder.startRuby(tag: Token.StartTag, name: String): Boolean {
    if (inScope("ruby")) {
        if (name == "rb" || name == "rtc") generateImpliedEndTags() else generateImpliedEndTags("rtc")
    }
    return insertRegular(tag)
}

private fun HtmlTreeBuilder.insertRegular(tag: Token.StartTag): Boolean {
    insertElementFor(tag)
    return true
}

private fun HtmlTreeBuilder.startOther(token: Token.StartTag, name: String): Boolean {
    val tag = tagFor(token)
    val state = tag.textState()
    return when {
        state != null -> handleTextState(token, this, state)
        !tag.isKnownTag() -> insertRegular(token)
        name in Constants.InBodyStartPClosers -> {
            closeParagraph()
            insertRegular(token)
        }
        name in Constants.InBodyStartToHead -> process(token, InHead)
        name in Constants.InBodyStartApplets -> {
            insertInline(token)
            insertMarkerToFormattingElements()
            framesetOk = false
            true
        }
        name in Constants.InBodyStartMedia -> {
            insertEmptyElementFor(token)
            true
        }
        name in Constants.InBodyStartDrop -> false
        else -> insertInline(token)
    }
}

private fun HtmlTreeBuilder.startTable(tag: Token.StartTag): Boolean {
    if (doc.quirksMode != Document.QuirksMode.QUIRKS) closeParagraph()
    insertElementFor(tag)
    framesetOk = false
    transition(InTable)
    return true
}
