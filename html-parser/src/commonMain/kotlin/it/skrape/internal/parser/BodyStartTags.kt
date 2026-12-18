package it.skrape.internal.parser

import it.skrape.internal.parser.HtmlTreeBuilder.Companion.isSpecial
import it.skrape.internal.parser.HtmlTreeBuilderState.*
import it.skrape.internal.parser.HtmlTreeBuilderState.Companion.handleTextState
import it.skrape.internal.parser.HtmlTreeBuilderState.Companion.mergeAttributes
import it.skrape.internal.parser.nodes.*

internal fun HtmlTreeBuilder.startInBody(tag: Token.StartTag): Boolean {
    val name = tag.normalName
    if (name.isFormattingTag()) return startFormatting(tag, name)
    return when (name) {
        "span" -> insertInline(tag)
        "html", "body", "frameset" -> startDocumentElement(tag, name)
        "li", "dd", "dt" -> startListItem(tag, name)
        "form", "button", "input", "select", "option", "optgroup" -> startControl(tag, name)
        "plaintext", "textarea", "xmp", "iframe", "noscript", "noembed" -> startText(tag, name)
        "script" -> process(tag, InHead)
        else -> startBlockOrInline(tag, name)
    }
}

private fun HtmlTreeBuilder.startDocumentElement(tag: Token.StartTag, name: String): Boolean {
    val body = openElements.getOrNull(1)?.takeIf { it.nameIs("body") }
    return when {
        name == "html" && !onStack("template") -> {
            openElements.firstOrNull()?.let { mergeAttributes(tag, it) }
            true
        }
        body == null -> false
        name == "body" && !onStack("template") -> {
            framesetOk = false
            getFromStack("body")?.let { mergeAttributes(tag, it) }
            true
        }
        name == "frameset" && framesetOk -> {
            body.remove()
            while (openElements.size > 1) openElements.removeAt(openElements.lastIndex)
            insertElementFor(tag)
            transition(InFrameset)
            true
        }
        else -> false
    }
}

private fun HtmlTreeBuilder.startListItem(tag: Token.StartTag, name: String): Boolean {
    framesetOk = false
    for (index in openElements.indices.reversed()) {
        val element = openElements[index]
        val matches = if (name == "li") element.nameIs("li") else element.normalName() in Constants.DdDt
        if (matches) processEndTag(element.normalName())
        if (matches || isSpecial(element) && element.normalName() !in Constants.InBodyStartLiBreakers) break
    }
    closeParagraph()
    insertElementFor(tag)
    return true
}

private fun HtmlTreeBuilder.startFormatting(tag: Token.StartTag, name: String): Boolean {
    if (name == "a" && getActiveFormattingElement("a") != null) {
        processEndTag("a")
        getFromStack("a")?.let {
            removeFromActiveFormattingElements(it)
            removeFromStack(it)
        }
    }
    reconstructFormattingElements()
    if (name == "nobr" && inScope("nobr")) {
        processEndTag("nobr")
        reconstructFormattingElements()
    }
    pushActiveFormattingElements(insertElementFor(tag))
    return true
}

private fun HtmlTreeBuilder.startControl(tag: Token.StartTag, name: String): Boolean {
    return when (name) {
        "form" -> {
            if (formElement != null && templateModeSize() == 0) return false
            if (inButtonScope("p")) closeElement("p")
            insertFormElement(tag, onStack = true)
            true
        }
        "button" -> {
            if (inButtonScope("button")) {
                processEndTag("button")
                process(tag)
            } else {
                insertInline(tag)
                framesetOk = false
            }
            true
        }
        "option", "optgroup" -> {
            if (inScope("select")) {
                if (name == "option") generateImpliedEndTags("optgroup") else generateImpliedEndTags()
            } else if (currentElementIs("option")) {
                pop()
            }
            insertInline(tag)
        }
        else -> startInputOrSelect(tag, name)
    }
}

private fun HtmlTreeBuilder.startInputOrSelect(tag: Token.StartTag, name: String): Boolean {
    if (selectContext()) return false
    val nested = inScope("select")
    if (nested) popStackToClose("select")
    return when {
        name == "input" -> {
            reconstructFormattingElements()
            val element = insertEmptyElementFor(tag)
            if (!element.attr("type").equals("hidden", ignoreCase = true)) framesetOk = false
            true
        }
        nested -> false
        else -> {
            framesetOk = false
            insertInline(tag)
        }
    }
}

private fun HtmlTreeBuilder.startText(tag: Token.StartTag, name: String): Boolean {
    when (name) {
        "plaintext" -> {
            closeParagraph()
            insertElementFor(tag)
            tokeniser.transition(TokeniserState.PLAINTEXT)
        }
        "noscript" -> {
            if (parser.scriptingEnabled) handleTextState(tag, this, TokeniserState.Rawtext) else insertInline(tag)
        }
        else -> {
            if (name == "textarea") ignoreNextLineFeed()
            if (name == "xmp") {
                closeParagraph()
                reconstructFormattingElements()
            }
            if (name != "noembed") framesetOk = false
            handleTextState(tag, this, tagFor(tag).textState())
        }
    }
    return true
}

internal fun HtmlTreeBuilder.insertInline(tag: Token.StartTag): Boolean {
    reconstructFormattingElements()
    insertElementFor(tag)
    return true
}

internal fun HtmlTreeBuilder.closeParagraph() {
    if (inButtonScope("p")) processEndTag("p")
}
