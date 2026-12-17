package it.skrape.internal.parser

import it.skrape.internal.parser.helper.Validate
import it.skrape.internal.parser.util.StringUtil
import it.skrape.internal.parser.nodes.Document
import it.skrape.internal.parser.nodes.Element
import it.skrape.internal.parser.HtmlTreeBuilder.Companion.isSpecial

/**
 * The Tree Builder's current state. Each state embodies the processing for the state, and transitions to other states.
 */
internal enum class HtmlTreeBuilderState {
    Initial {
        override fun process(
            t: Token,
            tb: HtmlTreeBuilder,
        ): Boolean {
            if (isWhitespace(t)) {
                return true // ignore whitespace until we get the first content
            } else if (t.isComment()) {
                tb.insertCommentNode(t.asComment())
            } else if (t.isDoctype()) {
                val d = t.asDoctype()
                tb.document.appendChild(d.toDocumentType())
                tb.document.quirksMode(d.documentMode())
                tb.transition(BeforeHtml)
            } else {
                // todo: check not iframe srcdoc

                // todo: check not iframe srcdoc
                tb.document.quirksMode(Document.QuirksMode.quirks) // missing doctype
                tb.transition(BeforeHtml)
                return tb.process(t) // re-process token
            }
            return true
        }
    },
    BeforeHtml {
        override fun process(
            t: Token,
            tb: HtmlTreeBuilder,
        ): Boolean {
            if (t.isDoctype()) {
                return false
            } else if (t.isComment()) {
                tb.insertCommentNode(t.asComment())
            } else if (t.isCharacter()) {
                // A single token can contain both ignorable whitespace and the first body text.
                val chars = t.asCharacter()
                val text = chars.getData().trimStart { StringUtil.isWhitespace(it.code) }
                if (text.isEmpty()) return true
                chars.data(text)
                return anythingElse(t, tb)
            } else if (t.isStartTag() && t.asStartTag().retrieveNormalName() == "html") {
                tb.insertElementFor(t.asStartTag())
                tb.transition(BeforeHead)
            } else if (t.isEndTag() &&
                StringUtil.inSorted(
                    t.asEndTag().retrieveNormalName(),
                    Constants.BeforeHtmlToHead,
                )
            ) {
                return anythingElse(t, tb)
            } else if (t.isEndTag()) {
                return false
            } else {
                return anythingElse(t, tb)
            }
            return true
        }

        private fun anythingElse(
            t: Token,
            tb: HtmlTreeBuilder,
        ): Boolean {
            tb.processStartTag("html")
            tb.transition(BeforeHead)
            return tb.process(t)
        }
    },
    BeforeHead {
        override fun process(
            t: Token,
            tb: HtmlTreeBuilder,
        ): Boolean {
            if (consumeLeadingSpace(t, tb, ignore = true)) return true
            if (t.isComment()) {
                tb.insertCommentNode(t.asComment())
            } else if (t.isDoctype()) {
                return false
            } else if (t.isStartTag() && t.asStartTag().retrieveNormalName() == "html") {
                return InBody.process(t, tb) // does not transition
            } else if (t.isStartTag() && t.asStartTag().retrieveNormalName() == "head") {
                val head: Element = tb.insertElementFor(t.asStartTag())
                tb.setHeadElement(head)
                tb.transition(InHead)
            } else if (t.isEndTag() &&
                StringUtil.inSorted(
                    t.asEndTag().retrieveNormalName(),
                    Constants.BeforeHtmlToHead,
                )
            ) {
                tb.processStartTag("head")
                return tb.process(t)
            } else if (t.isEndTag()) {
                return false
            } else {
                tb.processStartTag("head")
                return tb.process(t)
            }
            return true
        }
    },
    InHead {
        override fun process(t: Token, tb: HtmlTreeBuilder): Boolean {
            if (consumeLeadingSpace(t, tb)) return true
            val name: String
            when (t.type) {
                Token.TokenType.Comment -> tb.insertCommentNode(t.asComment())
                Token.TokenType.Doctype -> {
                    return false
                }

                Token.TokenType.StartTag -> {
                    val start: Token.StartTag = t.asStartTag()
                    name = start.retrieveNormalName()
                    if (name == "html") {
                        return InBody.process(t, tb)
                    } else if (StringUtil.inSorted(name, Constants.InHeadEmpty)) {
                        val el: Element = tb.insertEmptyElementFor(start)
                        // it.skrape.internal.parser special: update base the first time it is seen
                        if (name == "base" && el.hasAttr("href")) tb.maybeSetBaseUri(el)
                    } else if (name == "meta") {
                        tb.insertEmptyElementFor(start)
                    } else if (name == "title") {
                        handleTextState(start, tb, tb.tagFor(start).textState())
                    } else if (StringUtil.inSorted(name, Constants.InHeadRaw)) {
                        handleTextState(start, tb, tb.tagFor(start).textState())
                    } else if (name == "noscript") {
                        if (tb.parser.scriptingEnabled) {
                            handleTextState(start, tb, TokeniserState.Rawtext)
                        } else {
                            tb.insertElementFor(start)
                            tb.transition(InHeadNoscript)
                        }
                    } else if (name == "script") {
                        // skips some script rules as won't execute them
                        tb.tokeniser!!.transition(TokeniserState.ScriptData)
                        tb.markInsertionMode()
                        tb.transition(Text)
                        tb.insertElementFor(start)
                    } else if (name == "head") {
                        return false
                    } else if (name == "template") {
                        tb.insertElementFor(start)
                        tb.insertMarkerToFormattingElements()
                        tb.framesetOk(false)
                        tb.transition(InTemplate)
                        tb.pushTemplateMode(InTemplate)
                    } else {
                        return anythingElse(t, tb)
                    }
                }

                Token.TokenType.EndTag -> {
                    val end: Token.EndTag = t.asEndTag()
                    val name = end.retrieveNormalName()
                    if (name == "head") {
                        tb.pop()
                        tb.transition(AfterHead)
                    } else if (StringUtil.inSorted(name, Constants.InHeadEnd)) {
                        return anythingElse(t, tb)
                    } else if (name == "template") {
                        if (tb.onStack(name)) {
                            tb.generateImpliedEndTags(true)

                            tb.popStackToClose(name)
                            tb.clearFormattingElementsToLastMarker()
                            tb.popTemplateMode()
                            tb.resetInsertionMode()
                        }
                    } else {
                        return false
                    }
                }

                else -> return anythingElse(t, tb)
            }
            return true
        }

        private fun anythingElse(
            t: Token,
            tb: TreeBuilder,
        ): Boolean {
            tb.processEndTag("head")
            return tb.process(t)
        }
    },
    InHeadNoscript {
        override fun process(
            t: Token,
            tb: HtmlTreeBuilder,
        ): Boolean {
            if (t.isDoctype()) {
            } else if (t.isStartTag() && t.asStartTag().retrieveNormalName() == "html") {
                return tb.process(t, InBody)
            } else if (t.isEndTag() && t.asEndTag().retrieveNormalName() == "noscript") {
                tb.pop()
                tb.transition(InHead)
            } else if (isWhitespace(t) || t.isComment() || t.isStartTag() &&
                StringUtil.inSorted(
                    t.asStartTag().retrieveNormalName(),
                    Constants.InHeadNoScriptHead,
                )
            ) {
                return tb.process(t, InHead)
            } else if (t.isEndTag() && t.asEndTag().retrieveNormalName() == "br") {
                return anythingElse(t, tb)
            } else if (t.isStartTag() &&
                StringUtil.inSorted(
                    t.asStartTag().retrieveNormalName(),
                    Constants.InHeadNoscriptIgnore,
                ) || t.isEndTag()
            ) {
                return false
            } else {
                return anythingElse(t, tb)
            }
            return true
        }

        private fun anythingElse(
            t: Token,
            tb: HtmlTreeBuilder,
        ): Boolean {
            tb.pop()
            tb.transition(InHead)
            return tb.process(t)
        }
    },
    AfterHead {
        override fun process(
            t: Token,
            tb: HtmlTreeBuilder,
        ): Boolean {
            if (consumeLeadingSpace(t, tb)) return true
            if (t.isComment()) {
                tb.insertCommentNode(t.asComment())
            } else if (t.isDoctype()) {
            } else if (t.isStartTag()) {
                val startTag: Token.StartTag = t.asStartTag()
                val name: String = startTag.retrieveNormalName()
                if (name == "html") {
                    return tb.process(t, InBody)
                } else if (name == "body") {
                    tb.insertElementFor(startTag)
                    tb.framesetOk(false)
                    tb.transition(InBody)
                } else if (name == "frameset") {
                    tb.insertElementFor(startTag)
                    tb.transition(InFrameset)
                } else if (name in Constants.InBodyStartToHead) {
                    val head: Element = tb.getHeadElement()!!
                    tb.push(head)
                    tb.process(t, InHead)
                    tb.removeFromStack(head)
                } else if (name == "head") {
                    return false
                } else {
                    anythingElse(t, tb)
                }
            } else if (t.isEndTag()) {
                val name: String = t.asEndTag().retrieveNormalName()
                if (StringUtil.inSorted(name, Constants.AfterHeadBody)) {
                    anythingElse(t, tb)
                } else if (name == "template") {
                    tb.process(t, InHead)
                } else {
                    return false
                }
            } else {
                anythingElse(t, tb)
            }
            return true
        }

        private fun anythingElse(
            t: Token,
            tb: HtmlTreeBuilder,
        ): Boolean {
            tb.processStartTag("body")
            tb.framesetOk(true)
            return tb.process(t)
        }
    },
    InBody {
        override fun process(t: Token, tb: HtmlTreeBuilder): Boolean {
            when (t.type) {
                Token.TokenType.Character -> {
                    val c: Token.Character = t.asCharacter()
                    c.normalizeNulls(false)
                    if (c.getData().isEmpty()) return true
                    if (tb.framesetOk() && !isWhitespace(c)) tb.framesetOk(false)
                    tb.reconstructFormattingElements()
                    tb.insertCharacterToElement(c, tb.currentElement())
                }

                Token.TokenType.Comment -> {
                    tb.insertCommentNode(t.asComment())
                }

                Token.TokenType.Doctype -> {
                    return false
                }

                Token.TokenType.StartTag -> return inBodyStartTag(t, tb)
                Token.TokenType.EndTag -> return inBodyEndTag(t, tb)
                Token.TokenType.EOF -> {
                    if (tb.templateModeSize() > 0) return tb.process(t, InTemplate)
                }

                else -> {
                    Validate.wtf("Unexpected state: ${t.type}") // XmlDecl only in XmlTreeBuilder
                }
            }
            return true
        }

        private fun inBodyStartTag(t: Token, tb: HtmlTreeBuilder): Boolean {
            val startTag: Token.StartTag = t.asStartTag()
            val name: String = startTag.retrieveNormalName()
            val stack = tb.openElements
            var el: Element?
            when (name) {
                "a" -> {
                    if (tb.getActiveFormattingElement("a") != null) {
                        tb.processEndTag("a")

                        // still on stack?
                        val remainingA: Element? = tb.getFromStack("a")
                        if (remainingA != null) {
                            tb.removeFromActiveFormattingElements(remainingA)
                            tb.removeFromStack(remainingA)
                        }
                    }
                    tb.reconstructFormattingElements()
                    el = tb.insertElementFor(startTag)
                    tb.pushActiveFormattingElements(el)
                }

                "span" -> {
                    // same as final else, but short circuits lots of checks
                    tb.reconstructFormattingElements()
                    tb.insertElementFor(startTag)
                }

                "li" -> {
                    tb.framesetOk(false)
                    var i: Int = stack.size - 1
                    while (i > 0) {
                        el = stack[i]
                        if (el.nameIs("li")) {
                            tb.processEndTag("li")
                            break
                        }
                        if (isSpecial(el) && el.normalName() !in Constants.InBodyStartLiBreakers) {
                            break
                        }
                        i--
                    }
                    if (tb.inButtonScope("p")) {
                        tb.processEndTag("p")
                    }
                    tb.insertElementFor(startTag)
                }

                "html" -> {
                    if (tb.onStack("template")) return false // ignore
                    // otherwise, merge attributes onto real html (if present)
                    if (stack.isNotEmpty()) {
                        val html = tb.openElements[0]
                        mergeAttributes(startTag, html)
                    }
                }

                "body" -> {
                    if (stack.size < 2 || !stack[1].nameIs("body") ||
                        tb.onStack("template")
                    ) {
                        // only in fragment case
                        return false // ignore
                    } else {
                        tb.framesetOk(false)
                        // will be on stack if this is a nested body. won't be if closed (which is a variance from spec, which leaves it on)
                        val body = tb.getFromStack("body")
                        if (body != null) mergeAttributes(startTag, body)
                    }
                }

                "frameset" -> {
                    if (stack.size < 2 || !stack[1].nameIs("body")) {
                        // only in fragment case
                        return false // ignore
                    } else if (!tb.framesetOk()) {
                        return false // ignore frameset
                    } else {
                        val second = stack[1]
                        if (second.parent() != null) second.remove()
                        // pop up to html element
                        while (stack.size > 1) stack.removeAt(stack.size - 1)
                        tb.insertElementFor(startTag)
                        tb.transition(InFrameset)
                    }
                }

                "form" -> {
                    if (tb.getFormElement() != null && tb.templateModeSize() == 0) {
                        return false
                    }
                    if (tb.inButtonScope("p")) {
                        tb.closeElement("p")
                    }
                    tb.insertFormElement(startTag, onStack = true)
                }

                "plaintext" -> {
                    if (tb.inButtonScope("p")) {
                        tb.processEndTag("p")
                    }
                    tb.insertElementFor(startTag)
                    tb.tokeniser!!.transition(TokeniserState.PLAINTEXT) // once in, never gets out
                }

                "button" ->
                    if (tb.inButtonScope("button")) {
                        // close and reprocess

                        tb.processEndTag("button")
                        tb.process(startTag)
                    } else {
                        tb.reconstructFormattingElements()
                        tb.insertElementFor(startTag)
                        tb.framesetOk(false)
                    }

                "nobr" -> {
                    tb.reconstructFormattingElements()
                    if (tb.inScope("nobr")) {
                        tb.processEndTag("nobr")
                        tb.reconstructFormattingElements()
                    }
                    el = tb.insertElementFor(startTag)
                    tb.pushActiveFormattingElements(el)
                }

                "table" -> {
                    if (
                        tb.document.quirksMode() != Document.QuirksMode.quirks &&
                        tb.inButtonScope("p")
                    ) {
                        tb.processEndTag("p")
                    }
                    tb.insertElementFor(startTag)
                    tb.framesetOk(false)
                    tb.transition(InTable)
                }

                "input" -> {
                    if (tb.selectContext()) return false
                    if (tb.inScope("select")) tb.popStackToClose("select")
                    tb.reconstructFormattingElements()
                    el = tb.insertEmptyElementFor(startTag)
                    if (!el.attr("type").equals("hidden", ignoreCase = true)) tb.framesetOk(false)
                }

                "hr" -> {
                    if (tb.inButtonScope("p")) tb.processEndTag("p")
                    if (tb.inScope("select")) tb.generateImpliedEndTags()
                    tb.insertEmptyElementFor(startTag)
                    tb.framesetOk(false)
                }

                "image" -> {
                    if (tb.getFromStack("svg") == null) {
                        return tb.process(startTag.name("img")) // change <image> to <img>, unless in svg
                    } else {
                        tb.insertElementFor(startTag)
                    }
                }

                "textarea" -> {
                    tb.ignoreNextLineFeed()
                    tb.framesetOk(false)
                    handleTextState(startTag, tb, tb.tagFor(startTag).textState())
                }

                "xmp" -> {
                    if (tb.inButtonScope("p")) {
                        tb.processEndTag("p")
                    }
                    tb.reconstructFormattingElements()
                    tb.framesetOk(false)
                    handleTextState(startTag, tb, tb.tagFor(startTag).textState())
                }

                "iframe" -> {
                    tb.framesetOk(false)
                    handleTextState(startTag, tb, tb.tagFor(startTag).textState())
                }

                "script" -> return tb.process(t, InHead)

                "noscript" -> {
                    if (tb.parser.scriptingEnabled) {
                        handleTextState(startTag, tb, TokeniserState.Rawtext)
                    } else {
                        tb.reconstructFormattingElements()
                        tb.insertElementFor(startTag)
                    }
                }

                "noembed" ->
                    handleTextState(startTag, tb, tb.tagFor(startTag).textState())

                "select" -> {
                    if (tb.selectContext()) return false
                    if (tb.inScope("select")) {
                        tb.popStackToClose("select")
                        return false
                    }
                    tb.reconstructFormattingElements()
                    tb.insertElementFor(startTag)
                    tb.framesetOk(false)
                }

                "math" -> {
                    tb.reconstructFormattingElements()
                    tb.insertForeignElementFor(startTag, Parser.NamespaceMathml)
                }

                "svg" -> {
                    tb.reconstructFormattingElements()
                    tb.insertForeignElementFor(startTag, Parser.NamespaceSvg)
                }

                "h1", "h2", "h3", "h4", "h5", "h6" -> {
                    if (tb.inButtonScope("p")) {
                        tb.processEndTag("p")
                    }
                    if (StringUtil.inSorted(tb.currentElement().normalName(), Constants.Headings)) {
                        tb.pop()
                    }
                    tb.insertElementFor(startTag)
                }

                "pre", "listing" -> {
                    if (tb.inButtonScope("p")) {
                        tb.processEndTag("p")
                    }
                    tb.insertElementFor(startTag)
                    tb.ignoreNextLineFeed()
                    tb.framesetOk(false)
                }

                "dd", "dt" -> {
                    tb.framesetOk(false)
                    for (i in stack.indices.reversed()) {
                        el = stack[i]
                        if (el.normalName() in Constants.DdDt) {
                            tb.processEndTag(el.normalName())
                            break
                        }
                        if (isSpecial(el) && el.normalName() !in Constants.InBodyStartLiBreakers) {
                            break
                        }
                    }
                    if (tb.inButtonScope("p")) {
                        tb.processEndTag("p")
                    }
                    tb.insertElementFor(startTag)
                }

                "optgroup", "option" -> {
                    if (tb.inScope("select")) {
                        if (name == "option") tb.generateImpliedEndTags("optgroup") else tb.generateImpliedEndTags()
                    } else if (tb.currentElementIs("option")) tb.pop()
                    tb.reconstructFormattingElements()
                    tb.insertElementFor(startTag)
                }

                "rb", "rtc" -> {
                    if (tb.inScope("ruby")) {
                        tb.generateImpliedEndTags()
                    }
                    tb.insertElementFor(startTag)
                }

                "rp", "rt" -> {
                    if (tb.inScope("ruby")) {
                        tb.generateImpliedEndTags("rtc")
                    }
                    tb.insertElementFor(startTag)
                }

                "area", "br", "embed", "img", "keygen", "wbr" -> {
                    tb.reconstructFormattingElements()
                    tb.insertEmptyElementFor(startTag)
                    tb.framesetOk(false)
                }

                "b", "big", "code", "em", "font", "i", "s", "small", "strike", "strong", "tt", "u" -> {
                    tb.reconstructFormattingElements()
                    el = tb.insertElementFor(startTag)
                    tb.pushActiveFormattingElements(el)
                }

                else -> {
                    val tag = tb.tagFor(startTag)
                    val textState = tag.textState()
                    if (textState != null) { // custom rcdata or rawtext (if we were in head, will have auto-transitioned here)
                        handleTextState(startTag, tb, textState)
                    } else if (!tag.isKnownTag()) { // no other special rules for custom tags
                        tb.insertElementFor(startTag)
                    } else if (name in Constants.InBodyStartPClosers) {
                        if (tb.inButtonScope("p")) tb.processEndTag("p")
                        tb.insertElementFor(startTag)
                    } else if (name in Constants.InBodyStartToHead) {
                        return tb.process(t, InHead)
                    } else if (name in Constants.InBodyStartApplets) {
                        tb.reconstructFormattingElements()
                        tb.insertElementFor(startTag)
                        tb.insertMarkerToFormattingElements()
                        tb.framesetOk(false)
                    } else if (name in Constants.InBodyStartMedia) {
                        tb.insertEmptyElementFor(startTag)
                    } else if (name in Constants.InBodyStartDrop) {
                        return false
                    } else {
                        tb.reconstructFormattingElements()
                        tb.insertElementFor(startTag)
                    }
                }
            }
            return true
        }


        private fun inBodyEndTag(
            t: Token,
            tb: HtmlTreeBuilder,
        ): Boolean {
            val endTag: Token.EndTag = t.asEndTag()
            val name: String = endTag.retrieveNormalName()
            when (name) {
                "template" -> tb.process(t, InHead)
                "sarcasm", "span" -> // same as final fall through, but saves short circuit
                    return anyOtherEndTag(t, tb)

                "li" ->
                    if (!tb.inListItemScope(name)) {
                        return false
                    } else {
                        tb.generateImpliedEndTags(name)

                        tb.popStackToClose(name)
                    }

                "body" ->
                    if (!tb.inScope("body")) {
                        return false
                    } else {
                        tb.transition(AfterBody)
                    }

                "html" -> return if (!tb.onStack("body")) {
                    false // ignore
                } else {
                    tb.transition(AfterBody)
                    tb.process(t) // re-process
                }

                "form" ->
                    if (tb.templateModeSize() == 0) {
                        val currentForm: Element? = tb.getFormElement()
                        tb.setFormElement(null)
                        if (currentForm == null || !tb.inScope(name)) {
                            return false
                        }
                        tb.generateImpliedEndTags()

                        // remove currentForm from stack. will shift anything under up.
                        tb.removeFromStack(currentForm)
                    } else { // template on stack
                        if (!tb.inScope(name)) {
                            return false
                        }
                        tb.generateImpliedEndTags()

                        tb.popStackToClose(name)
                    }

                "p" ->
                    if (!tb.inButtonScope(name)) {
                        tb.processStartTag(name) // if no p to close, creates an empty <p></p>
                        return tb.process(endTag)
                    } else {
                        tb.generateImpliedEndTags(name)

                        tb.popStackToClose(name)
                    }

                "dd", "dt" ->
                    if (!tb.inScope(name)) {
                        return false
                    } else {
                        tb.generateImpliedEndTags(name)

                        tb.popStackToClose(name)
                    }

                "h1", "h2", "h3", "h4", "h5", "h6" ->
                    if (!tb.inScope(Constants.Headings)) {
                        return false
                    } else {
                        tb.generateImpliedEndTags(name)

                        tb.popStackToClose(*Constants.Headings)
                    }

                "br" -> {
                    tb.processStartTag("br")
                    return false
                }

                else -> // todo - move rest to switch if desired
                    if (name in Constants.InBodyEndAdoptionFormatters) {
                        return inBodyEndTagAdoption(t, tb)
                    } else if (name in Constants.InBodyEndClosers) {
                        if (!tb.inScope(name)) {
                            // nothing to close

                            return false
                        } else {
                            tb.generateImpliedEndTags()

                            tb.popStackToClose(name)
                        }
                    } else if (name in Constants.InBodyStartApplets) {
                        if (!tb.inScope("name")) {
                            if (!tb.inScope(name)) {
                                return false
                            }
                            tb.generateImpliedEndTags()

                            tb.popStackToClose(name)
                            tb.clearFormattingElementsToLastMarker()
                        }
                    } else {
                        return anyOtherEndTag(t, tb)
                    }
            }
            return true
        }

        // A special element above the matching HTML element blocks the end tag. Nothing
        // changes on the stack until a match is found, so no snapshot or second search is needed.
        private fun anyOtherEndTag(t: Token, tb: HtmlTreeBuilder): Boolean {
            val name = t.asEndTag().retrieveNormalName()
            val stack = tb.openElements
            for (index in stack.indices.reversed()) {
                val node = stack[index]
                if (node.elementIs(name, Parser.NamespaceHtml)) {
                    tb.generateImpliedEndTags(name)
                    tb.popStackToClose(name)
                    return true
                }
                if (isSpecial(node)) break
            }
            return false
        }

        // https://html.spec.whatwg.org/multipage/parsing.html#adoption-agency-algorithm
        private fun inBodyEndTagAdoption(t: Token, tb: HtmlTreeBuilder): Boolean {
            val subject = t.asEndTag().normalName
            // The common case has no furthest block and no intervening formatting elements.
            if (tb.currentElementIs(subject) && tb.formattingElements.lastOrNull() === tb.currentElement()) {
                tb.removeLastFormattingElement()
                tb.pop()
                return true
            }
            if (tb.currentElementIs(subject) && !tb.isInActiveFormattingElements(tb.currentElement())) {
                tb.pop()
                return true
            }

            val stack = tb.openElements
            val active = tb.formattingElements
            repeat(8) {
                val formatting = tb.getActiveFormattingElement(subject) ?: return anyOtherEndTag(t, tb)
                val start = stack.indexOfLast { it === formatting }
                if (start < 0) {
                    tb.removeFromActiveFormattingElements(formatting)
                    return true
                }
                if (!tb.inScope(formatting.normalName())) return false

                var end = start + 1
                while (end < stack.size && !isSpecial(stack[end])) end++
                if (end == stack.size) {
                    while (stack.size > start) tb.pop()
                    tb.removeFromActiveFormattingElements(formatting)
                    return true
                }

                val ancestor = stack[start - 1]
                val block = stack[end]
                var last = block
                var bookmarkAfter: Element? = null
                // Removing a stack entry must not switch traversal to the DOM parent.
                // Walking backwards keeps lower indices stable even after a removal.
                for (i in end - 1 downTo start + 1) {
                    val node = stack[i]
                    val pos = active.indexOfLast { it === node }
                    if (pos < 0 || end - i > 3) {
                        if (pos >= 0) active.removeAt(pos)
                        stack.removeAt(i)
                        continue
                    }
                    val replacement = tb.copyFormattingElement(node)
                    active[pos] = replacement
                    stack[i] = replacement
                    if (last === block) bookmarkAfter = replacement
                    replacement.appendChild(last)
                    last = replacement
                }

                tb.insertNode(last, ancestor)
                val adopted = tb.copyFormattingElement(formatting)
                for (child in block.childNodes()) adopted.appendChild(child)
                block.appendChild(adopted)
                // A bookmark is relative to its neighbours. Earlier removals can shift its index.
                if (bookmarkAfter == null) {
                    active[active.indexOfLast { it === formatting }] = adopted
                } else {
                    tb.removeFromActiveFormattingElements(formatting)
                    active.add(active.indexOfLast { it === bookmarkAfter } + 1, adopted)
                }
                stack.removeAt(start)
                tb.insertOnStackAfter(block, adopted)
            }
            return true
        }
    },
    Text {
        // in script, style etc. normally treated as data tags
        override fun process(t: Token, tb: HtmlTreeBuilder): Boolean {
            if (t.isCharacter()) {
                tb.insertCharacterNode(t.asCharacter())
            } else if (t.isEOF()) {
                // if current node is script: already started
                tb.pop()
                tb.transition(tb.originalState())
                if (tb.state() === Text)  // stack is such that we couldn't transition out; just close
                    tb.transition(InBody)
                return tb.process(t)
            } else if (t.isEndTag()) {
                val closed = tb.pop()
                tb.transition(tb.originalState())
                if (closed.elementIs("script", Parser.NamespaceHtml)) tb.runScript(closed)
            }
            return true
        }
    },
    InTable {
        override fun process(t: Token, tb: HtmlTreeBuilder): Boolean {
            if (t.isCharacter() && StringUtil.inSorted(tb.currentElement().normalName(), Constants.InTableFoster)) {
                tb.resetPendingTableCharacters()
                tb.markInsertionMode()
                tb.transition(InTableText)
                return tb.process(t)
            } else if (t.isComment()) {
                tb.insertCommentNode(t.asComment())
                return true
            } else if (t.isDoctype()) {
                return false
            } else if (t.isStartTag()) {
                val startTag: Token.StartTag = t.asStartTag()
                val name: String = startTag.retrieveNormalName()
                if (name == "caption") {
                    tb.clearStackToTableContext()
                    tb.insertMarkerToFormattingElements()
                    tb.insertElementFor(startTag)
                    tb.transition(InCaption)
                } else if (name == "colgroup") {
                    tb.clearStackToTableContext()
                    tb.insertElementFor(startTag)
                    tb.transition(InColumnGroup)
                } else if (name == "col") {
                    tb.clearStackToTableContext()
                    tb.processStartTag("colgroup")
                    return tb.process(t)
                } else if (StringUtil.inSorted(name, Constants.InTableToBody)) {
                    tb.clearStackToTableContext()
                    tb.insertElementFor(startTag)
                    tb.transition(InTableBody)
                } else if (StringUtil.inSorted(name, Constants.InTableAddBody)) {
                    tb.clearStackToTableContext()
                    tb.processStartTag("tbody")
                    return tb.process(t)
                } else if (name == "table") {
                    return if (!tb.inTableScope(name)) { // ignore it
                        false
                    } else {
                        tb.popStackToClose(name)
                        if (!tb.resetInsertionMode()) {
                            // not per spec - but haven't transitioned out of table. so try something else
                            tb.insertElementFor(startTag)
                            return true
                        }
                        tb.process(t)
                    }
                } else if (StringUtil.inSorted(name, Constants.InTableToHead)) {
                    return tb.process(t, InHead)
                } else if (name == "input") {
                    if (!(
                                startTag.hasAttributes() &&
                                        startTag.attributes!!["type"].equals(
                                            "hidden",
                                            ignoreCase = true,
                                        )
                                )
                    ) {
                        return anythingElse(t, tb)
                    } else {
                        tb.insertEmptyElementFor(startTag)
                    }
                } else if (name == "form") {
                    if (tb.getFormElement() != null && tb.templateModeSize() == 0) return false
                    tb.insertFormElement(startTag, onStack = false)
                } else {
                    return anythingElse(t, tb)
                }
                return true // todo: check if should return processed http://www.whatwg.org/specs/web-apps/current-work/multipage/tree-construction.html#parsing-main-intable
            } else if (t.isEndTag()) {
                val endTag: Token.EndTag = t.asEndTag()
                val name: String = endTag.retrieveNormalName()
                if (name == "table") {
                    if (!tb.inTableScope(name)) {
                        return false
                    } else {
                        tb.popStackToClose("table")
                        tb.resetInsertionMode()
                    }
                } else if (StringUtil.inSorted(name, Constants.InTableEndErr)) {
                    return false
                } else if (name == "template") {
                    tb.process(t, InHead)
                } else {
                    return anythingElse(t, tb)
                }
                return true // todo: as above todo
            } else if (t.isEOF()) {
                return true // stops parsing
            }
            return anythingElse(t, tb)
        }

        fun anythingElse(t: Token, tb: HtmlTreeBuilder): Boolean {
            tb.processWithFosterParenting(t)
            return true
        }
    },
    InTableText {
        override fun process(t: Token, tb: HtmlTreeBuilder): Boolean {
            if (t.type === Token.TokenType.Character) {
                tb.addPendingTableCharacters(t.asCharacter()) // gets to insertCharacterNode, which strips nulls
            } else {
                // insert gathered table text into the correct element:
                if (tb.getPendingTableCharacters().isNotEmpty()) {
                    val og = tb.currentToken // update current token, so we can track cursor pos correctly
                    for (c in tb.getPendingTableCharacters()) {
                        tb.currentToken = c
                        if (!isWhitespace(c)) {
                            // InTable anything else section:

                            if (StringUtil.inSorted(tb.currentElement().normalName(), Constants.InTableFoster)) {
                                tb.processWithFosterParenting(c)
                            } else {
                                tb.process(c, InBody)
                            }
                        } else {
                            tb.insertCharacterNode(c)
                        }
                    }
                    tb.currentToken = og
                    tb.resetPendingTableCharacters()
                }
                tb.transition(tb.originalState())
                return tb.process(t)
            }
            return true
        }
    },
    InCaption {
        override fun process(
            t: Token,
            tb: HtmlTreeBuilder,
        ): Boolean {
            if (t.isEndTag() && t.asEndTag().retrieveNormalName() == "caption") {
                if (!tb.inTableScope("caption")) { // fragment case

                    return false
                } else {
                    tb.generateImpliedEndTags()

                    tb.popStackToClose("caption")
                    tb.clearFormattingElementsToLastMarker()
                    tb.transition(InTable)
                }
            } else if ((
                        t.isStartTag() &&
                                StringUtil.inSorted(t.asStartTag().retrieveNormalName(), Constants.InCellCol) ||
                                t.isEndTag() && t.asEndTag().retrieveNormalName() == "table"
                        )
            ) {
                // same as above but processes after transition
                if (!tb.inTableScope("caption")) { // fragment case

                    return false
                }
                tb.generateImpliedEndTags(false)

                tb.popStackToClose("caption")
                tb.clearFormattingElementsToLastMarker()
                tb.transition(InTable)
                InTable.process(t, tb) // doesn't check foreign context
            } else if (t.isEndTag() &&
                StringUtil.inSorted(
                    t.asEndTag().retrieveNormalName(),
                    Constants.InCaptionIgnore,
                )
            ) {
                return false
            } else {
                return tb.process(t, InBody)
            }
            return true
        }
    },
    InColumnGroup {
        override fun process(
            t: Token,
            tb: HtmlTreeBuilder,
        ): Boolean {
            if (consumeLeadingSpace(t, tb)) return true
            when (t.type) {
                Token.TokenType.Comment -> tb.insertCommentNode(t.asComment())
                Token.TokenType.Doctype -> Unit
                Token.TokenType.StartTag -> {
                    val startTag: Token.StartTag = t.asStartTag()
                    when (startTag.retrieveNormalName()) {
                        "html" -> return tb.process(t, InBody)
                        "col" -> tb.insertEmptyElementFor(startTag)
                        "template" -> tb.process(t, InHead)
                        else -> return anythingElse(t, tb)
                    }
                }

                Token.TokenType.EndTag -> {
                    val endTag: Token.EndTag = t.asEndTag()
                    val name: String = endTag.retrieveNormalName()
                    when (name) {
                        "colgroup" ->
                            if (!tb.currentElementIs(name)) {
                                return false
                            } else {
                                tb.pop()
                                tb.transition(InTable)
                            }

                        "template" -> tb.process(t, InHead)
                        else -> return anythingElse(t, tb)
                    }
                }

                Token.TokenType.EOF -> return if (tb.currentElementIs("html")) {
                    true // stop parsing; frag case
                } else {
                    anythingElse(t, tb)
                }

                else -> return anythingElse(t, tb)
            }
            return true
        }

        private fun anythingElse(
            t: Token,
            tb: HtmlTreeBuilder,
        ): Boolean {
            if (!tb.currentElementIs("colgroup")) {
                return false
            }
            tb.pop()
            tb.transition(InTable)
            tb.process(t)
            return true
        }
    },
    InTableBody {
        override fun process(t: Token, tb: HtmlTreeBuilder): Boolean {
            val name: String
            when (t.type) {
                Token.TokenType.StartTag -> {
                    val startTag: Token.StartTag = t.asStartTag()
                    name = startTag.retrieveNormalName()
                    if (name == "tr") {
                        tb.clearStackToTableBodyContext()
                        tb.insertElementFor(startTag)
                        tb.transition(InRow)
                    } else if (StringUtil.inSorted(name, Constants.InCellNames)) {
                        tb.processStartTag("tr")
                        return tb.process(startTag)
                    } else {
                        return if (StringUtil.inSorted(name, Constants.InTableBodyExit)) {
                            exitTableBody(t, tb)
                        } else {
                            anythingElse(t, tb)
                        }
                    }
                }

                Token.TokenType.EndTag -> {
                    val endTag: Token.EndTag = t.asEndTag()
                    val name = endTag.retrieveNormalName()
                    if (StringUtil.inSorted(name, Constants.InTableEndIgnore)) {
                        if (!tb.inTableScope(name)) {
                            return false
                        } else {
                            tb.clearStackToTableBodyContext()
                            tb.pop()
                            tb.transition(InTable)
                        }
                    } else if (name == "table") {
                        return exitTableBody(t, tb)
                    } else if (StringUtil.inSorted(name, Constants.InTableBodyEndIgnore)) {
                        return false
                    } else {
                        return anythingElse(t, tb)
                    }
                }

                else -> return anythingElse(t, tb)
            }
            return true
        }

        private fun exitTableBody(t: Token, tb: HtmlTreeBuilder): Boolean {
            if (!(tb.inTableScope("tbody") || tb.inTableScope("thead") || tb.inScope("tfoot"))) {
                // frag case

                return false
            }
            tb.clearStackToTableBodyContext()
            tb.processEndTag(tb.currentElement().normalName()) // tbody, tfoot, thead
            return tb.process(t)
        }

        private fun anythingElse(t: Token, tb: HtmlTreeBuilder): Boolean {
            return tb.process(t, InTable)
        }
    },
    InRow {
        override fun process(t: Token, tb: HtmlTreeBuilder): Boolean {
            if (t.isStartTag()) {
                val startTag: Token.StartTag = t.asStartTag()
                val name: String = startTag.retrieveNormalName()
                if (StringUtil.inSorted(name, Constants.InCellNames)) { // td, th
                    tb.clearStackToTableRowContext()
                    tb.insertElementFor(startTag)
                    tb.transition(InCell)
                    tb.insertMarkerToFormattingElements()
                } else if (StringUtil.inSorted(
                        name,
                        Constants.InRowMissing,
                    )
                ) { // "caption", "col", "colgroup", "tbody", "tfoot", "thead", "tr"
                    if (!tb.inTableScope("tr")) {
                        return false
                    }
                    tb.clearStackToTableRowContext()
                    tb.pop() // tr
                    tb.transition(InTableBody)
                    return tb.process(t)
                } else {
                    return anythingElse(t, tb)
                }
            } else if (t.isEndTag()) {
                val endTag: Token.EndTag = t.asEndTag()
                val name: String = endTag.retrieveNormalName()
                if (name == "tr") {
                    if (!tb.inTableScope(name)) {
                        return false
                    }
                    tb.clearStackToTableRowContext()
                    tb.pop() // tr
                    tb.transition(InTableBody)
                } else if (name == "table") {
                    if (!tb.inTableScope("tr")) {
                        return false
                    }
                    tb.clearStackToTableRowContext()
                    tb.pop() // tr
                    tb.transition(InTableBody)
                    return tb.process(t)
                } else if (StringUtil.inSorted(name, Constants.InTableToBody)) { // "tbody", "tfoot", "thead"
                    if (!tb.inTableScope(name)) {
                        return false
                    }
                    if (!tb.inTableScope("tr")) {
                        // not an error per spec?
                        return false
                    }
                    tb.clearStackToTableRowContext()
                    tb.pop() // tr
                    tb.transition(InTableBody)
                    return tb.process(t)
                } else if (StringUtil.inSorted(name, Constants.InRowIgnore)) {
                    return false
                } else {
                    return anythingElse(t, tb)
                }
            } else {
                return anythingElse(t, tb)
            }
            return true
        }

        private fun anythingElse(t: Token, tb: HtmlTreeBuilder): Boolean {
            return tb.process(t, InTable)
        }
    },
    InCell {
        override fun process(t: Token, tb: HtmlTreeBuilder): Boolean {
            if (t.isEndTag()) {
                val endTag: Token.EndTag = t.asEndTag()
                val name: String = endTag.retrieveNormalName()
                if (StringUtil.inSorted(name, Constants.InCellNames)) { // td, th
                    if (!tb.inTableScope(name)) {
                        tb.transition(InRow) // might not be in scope if empty: <td /> and processing fake end tag
                        return false
                    }
                    tb.generateImpliedEndTags()

                    tb.popStackToClose(name)
                    tb.clearFormattingElementsToLastMarker()
                    tb.transition(InRow)
                } else if (StringUtil.inSorted(name, Constants.InCellBody)) {
                    return false
                } else if (StringUtil.inSorted(name, Constants.InCellTable)) {
                    if (!tb.inTableScope(name)) {
                        return false
                    }
                    closeCell(tb)
                    return tb.process(t)
                } else {
                    return anythingElse(t, tb)
                }
            } else if (t.isStartTag() &&
                StringUtil.inSorted(t.asStartTag().retrieveNormalName(), Constants.InCellCol)
            ) {
                if (!(tb.inTableScope("td") || tb.inTableScope("th"))) {
                    return false
                }
                closeCell(tb)
                return tb.process(t)
            } else {
                return anythingElse(t, tb)
            }
            return true
        }

        private fun anythingElse(
            t: Token,
            tb: HtmlTreeBuilder,
        ): Boolean {
            return tb.process(t, InBody)
        }

        private fun closeCell(tb: HtmlTreeBuilder) {
            if (tb.inTableScope("td")) tb.processEndTag("td") else tb.processEndTag("th") // only here if th or td in scope
        }
    },
    InTemplate {
        override fun process(
            t: Token,
            tb: HtmlTreeBuilder,
        ): Boolean {
            val name: String
            when (t.type) {
                Token.TokenType.Character, Token.TokenType.Comment, Token.TokenType.Doctype ->
                    tb.process(
                        t,
                        InBody,
                    )

                Token.TokenType.StartTag -> {
                    name = t.asStartTag().retrieveNormalName()
                    if (StringUtil.inSorted(name, Constants.InTemplateToHead)) {
                        tb.process(t, InHead)
                    } else if (StringUtil.inSorted(
                            name,
                            Constants.InTemplateToTable,
                        )
                    ) {
                        tb.popTemplateMode()
                        tb.pushTemplateMode(InTable)
                        tb.transition(InTable)
                        return tb.process(t)
                    } else if (name == "col") {
                        tb.popTemplateMode()
                        tb.pushTemplateMode(InColumnGroup)
                        tb.transition(InColumnGroup)
                        return tb.process(t)
                    } else if (name == "tr") {
                        tb.popTemplateMode()
                        tb.pushTemplateMode(InTableBody)
                        tb.transition(InTableBody)
                        return tb.process(t)
                    } else if (name == "td" || name == "th") {
                        tb.popTemplateMode()
                        tb.pushTemplateMode(InRow)
                        tb.transition(InRow)
                        return tb.process(t)
                    } else {
                        tb.popTemplateMode()
                        tb.pushTemplateMode(InBody)
                        tb.transition(InBody)
                        return tb.process(t)
                    }
                }

                Token.TokenType.EndTag -> {
                    name = t.asEndTag().retrieveNormalName()
                    if (name == "template") {
                        tb.process(t, InHead)
                    } else {
                        return false
                    }
                }

                Token.TokenType.EOF -> return true // only the fragment context can remain

                else -> {
                    Validate.wtf("Unexpected state: ${t.type}")
                }
            }
            return true
        }
    },
    AfterBody {
        override fun process(t: Token, tb: HtmlTreeBuilder): Boolean {
            if (isWhitespace(t)) {
                return tb.process(t, InBody)
            } else if (t.isComment()) {
                tb.insertCommentNode(t.asComment()) // into html node
            } else if (t.isDoctype()) {
                return false
            } else if (t.isStartTag() && t.asStartTag().retrieveNormalName() == "html") {
                return tb.process(t, InBody)
            } else if (t.isEndTag() && t.asEndTag().retrieveNormalName() == "html") {
                if (tb.isFragmentParsing) {
                    return false
                } else {
                    tb.transition(AfterAfterBody)
                }
            } else if (t.isEOF()) {
                // chillax! we're done
            } else {
                tb.resetBody()
                return tb.process(t)
            }
            return true
        }
    },
    InFrameset {
        override fun process(
            t: Token,
            tb: HtmlTreeBuilder,
        ): Boolean {
            if (t is Token.Character) {
                val space = t.getData().filter { StringUtil.isWhitespace(it.code) }
                if (space.isNotEmpty()) tb.insertCharacterNode(t.data(space))
            } else if (t.isComment()) {
                tb.insertCommentNode(t.asComment())
            } else if (t.isDoctype()) {
                return false
            } else if (t.isStartTag()) {
                val start: Token.StartTag = t.asStartTag()
                when (start.retrieveNormalName()) {
                    "html" -> return tb.process(start, InBody)
                    "frameset" -> tb.insertElementFor(start)
                    "frame" -> tb.insertEmptyElementFor(start)
                    "noframes" -> return tb.process(start, InHead)
                    else -> {
                        return false
                    }
                }
            } else if (t.isEndTag() && t.asEndTag().retrieveNormalName() == "frameset") {
                if (!tb.currentElementIs("frameset")) { // frag

                    return false
                } else {
                    tb.pop()
                    if (!tb.isFragmentParsing && !tb.currentElementIs("frameset")) {
                        tb.transition(AfterFrameset)
                    }
                }
            } else if (t.isEOF()) {
                if (!tb.currentElementIs("html")) {
                    return true
                }
            } else {
                return false
            }
            return true
        }
    },
    AfterFrameset {
        override fun process(
            t: Token,
            tb: HtmlTreeBuilder,
        ): Boolean {
            if (t is Token.Character) {
                val space = t.getData().filter { StringUtil.isWhitespace(it.code) }
                if (space.isNotEmpty()) tb.insertCharacterNode(t.data(space))
            } else if (t.isComment()) {
                tb.insertCommentNode(t.asComment())
            } else if (t.isDoctype()) {
                return false
            } else if (t.isStartTag() && t.asStartTag().retrieveNormalName() == "html") {
                return tb.process(t, InBody)
            } else if (t.isEndTag() && t.asEndTag().retrieveNormalName() == "html") {
                tb.transition(AfterAfterFrameset)
            } else if (t.isStartTag() && t.asStartTag().retrieveNormalName() == "noframes") {
                return tb.process(t, InHead)
            } else if (t.isEOF()) {
                // cool your heels, we're complete
            } else {
                return false
            }
            return true
        }
    },
    AfterAfterBody {
        override fun process(
            t: Token,
            tb: HtmlTreeBuilder,
        ): Boolean {
            if (t.isComment()) {
                tb.insertCommentNode(t.asComment())
            } else if (t.isDoctype() || t.isStartTag() &&
                t.asStartTag().retrieveNormalName() == "html"
            ) {
                return tb.process(t, InBody)
            } else if (isWhitespace(t)) {
                return tb.process(t, InBody)
            } else if (t.isEOF()) {
                // nice work chuck
            } else {
                tb.resetBody()
                return tb.process(t)
            }
            return true
        }
    },
    AfterAfterFrameset {
        override fun process(
            t: Token,
            tb: HtmlTreeBuilder,
        ): Boolean {
            if (t.isComment()) {
                tb.insertCommentNode(t.asComment())
            } else if (t.isDoctype() || isWhitespace(t) || t.isStartTag() &&
                t.asStartTag()
                    .retrieveNormalName() == "html"
            ) {
                return tb.process(t, InBody)
            } else if (t.isEOF()) {
                // nice work chuck
            } else if (t.isStartTag() && t.asStartTag().retrieveNormalName() == "noframes") {
                return tb.process(t, InHead)
            } else {
                return false
            }
            return true
        }
    },
    ForeignContent {
        // https://html.spec.whatwg.org/multipage/parsing.html#parsing-main-inforeign
        override fun process(t: Token, tb: HtmlTreeBuilder): Boolean {
            when (t.type) {
                Token.TokenType.Character -> {
                    val c: Token.Character = t.asCharacter()
                    if (c.getData().any { it != TokeniserState.nullChar && !StringUtil.isWhitespace(it.code) }) {
                        tb.framesetOk(false)
                    }
                    tb.insertCharacterNode(c, true)
                }

                Token.TokenType.Comment -> tb.insertCommentNode(t.asComment())
                Token.TokenType.Doctype -> Unit
                Token.TokenType.StartTag -> {
                    val start: Token.StartTag = t.asStartTag()
                    if (StringUtil.isIn(start.normalName!!, *Constants.InForeignToHtml)) {
                        return exitForeignContent(t, tb)
                    }
                    if (start.normalName.equals("font") && (
                                start.hasAttributeIgnoreCase("color") ||
                                        start.hasAttributeIgnoreCase("face") ||
                                        start.hasAttributeIgnoreCase("size")
                                )
                    ) {
                        return exitForeignContent(t, tb)
                    }

                    // Any other start:
                    val namespace: String = tb.adjustedCurrentElement().tag().namespace()
                    tb.insertForeignElementFor(start, namespace)

                    // (self-closing handled in insert)
                    // if self-closing svg script -- level and execution elided

                    // seemingly not in spec, but as browser behavior, get into ScriptData state for svg script; and allow custom data tags
                    val textState = tb.tagFor(start.name(), start.normalName!!, namespace, tb.settings).textState()
                    if (textState != null) {
                        if (start.normalName == "script") tb.tokeniser!!.transition(TokeniserState.ScriptData)
                        else tb.tokeniser!!.transition(textState)
                    }
                }

                Token.TokenType.EndTag -> {
                    val end: Token.EndTag = t.asEndTag()
                    if (end.normalName.equals("br") || end.normalName.equals("p")) {
                        return exitForeignContent(t, tb)
                    }
                    if (end.normalName.equals("script") &&
                        tb.currentElementIs(
                            "script",
                            Parser.NamespaceSvg,
                        )
                    ) {
                        // script level and execution elided.
                        tb.pop()
                        return true
                    }

                    val stack = tb.openElements
                    for (i in stack.lastIndex downTo 1) {
                        val element = stack[i]
                        if (element.nameIs(end.normalName)) {
                            tb.popStackToCloseAnyNamespace(element.normalName())
                            return true
                        }
                        if (stack[i - 1].tag().namespace() == Parser.NamespaceHtml) return processAsHtml(t, tb)
                    }
                }

                Token.TokenType.EOF -> {
                    // won't come through here, but for completion:
                }

                else -> {
                    Validate.wtf("Unexpected state: ${t.type}") // XmlDecl only in XmlTreeBuilder
                }
            }
            return true
        }

        private fun exitForeignContent(t: Token, tb: HtmlTreeBuilder): Boolean {
            while (tb.openElements.isNotEmpty()) {
                val node = tb.currentElement()
                if (node.tag().namespace() == Parser.NamespaceHtml ||
                    HtmlTreeBuilder.isHtmlIntegration(node) || HtmlTreeBuilder.isMathmlTextIntegration(node)
                ) break
                tb.pop()
            }
            return processAsHtml(t, tb)
        }

        fun processAsHtml(t: Token, tb: HtmlTreeBuilder): Boolean {
            return tb.state()!!.process(t, tb)
        }
    },
    ;

    abstract fun process(t: Token, tb: HtmlTreeBuilder): Boolean

    // lists of tags to search through
    object Constants {
        val InHeadEmpty: Array<String> = arrayOf("base", "basefont", "bgsound", "link")
        val InHeadRaw: Array<String> = arrayOf("noframes", "style")
        val InHeadEnd: Array<String> = arrayOf("body", "br", "html")
        val AfterHeadBody: Array<String> = arrayOf("body", "br", "html")
        val BeforeHtmlToHead: Array<String> = arrayOf("body", "br", "head", "html")
        val InHeadNoScriptHead: Array<String> =
            arrayOf("basefont", "bgsound", "link", "meta", "noframes", "style")
        val InBodyStartToHead = setOf(
            "base",
            "basefont",
            "bgsound",
            "link",
            "meta",
            "noframes",
            "script",
            "style",
            "template",
            "title",
        )
        val InBodyStartPClosers = setOf(
            "address", "article", "aside", "blockquote", "center", "details", "dialog", "dir", "div", "dl",
            "fieldset", "figcaption", "figure", "footer", "header", "hgroup", "main", "menu", "nav", "ol",
            "p", "search", "section", "summary", "ul",
        )
        val Headings: Array<String> = arrayOf("h1", "h2", "h3", "h4", "h5", "h6")
        val InBodyStartLiBreakers: Array<String> = arrayOf("address", "div", "p")
        val DdDt: Array<String> = arrayOf("dd", "dt")
        val InBodyStartApplets: Array<String> = arrayOf("applet", "marquee", "object")
        val InBodyStartMedia: Array<String> = arrayOf("param", "source", "track")
        val InBodyStartDrop = setOf(
            "caption",
            "col",
            "colgroup",
            "frame",
            "head",
            "tbody",
            "td",
            "tfoot",
            "th",
            "thead",
            "tr",
        )
        val InBodyEndClosers = setOf(
            "address",
            "article",
            "aside",
            "blockquote",
            "button",
            "center",
            "details",
            "dialog",
            "dir",
            "div",
            "dl",
            "fieldset",
            "figcaption",
            "figure",
            "footer",
            "header",
            "hgroup",
            "listing",
            "main",
            "menu",
            "nav",
            "ol",
            "pre",
            "search",
            "section",
            "select",
            "summary",
            "ul",
        )
        val InBodyEndAdoptionFormatters = setOf(
            "a",
            "b",
            "big",
            "code",
            "em",
            "font",
            "i",
            "nobr",
            "s",
            "small",
            "strike",
            "strong",
            "tt",
            "u",
        )
        val InTableToBody: Array<String> = arrayOf("tbody", "tfoot", "thead")
        val InTableAddBody: Array<String> = arrayOf("td", "th", "tr")
        val InTableToHead: Array<String> = arrayOf("script", "style", "template")
        val InCellNames: Array<String> = arrayOf("td", "th")
        val InCellBody: Array<String> = arrayOf("body", "caption", "col", "colgroup", "html")
        val InCellTable: Array<String> = arrayOf("table", "tbody", "tfoot", "thead", "tr")
        val InCellCol: Array<String> = arrayOf(
            "caption",
            "col",
            "colgroup",
            "tbody",
            "td",
            "tfoot",
            "th",
            "thead",
            "tr",
        )
        val InTableEndErr: Array<String> = arrayOf(
            "body",
            "caption",
            "col",
            "colgroup",
            "html",
            "tbody",
            "td",
            "tfoot",
            "th",
            "thead",
            "tr",
        )
        val InTableFoster: Array<String> = arrayOf("table", "tbody", "tfoot", "thead", "tr")
        val InTableBodyExit: Array<String> = arrayOf("caption", "col", "colgroup", "tbody", "tfoot", "thead")
        val InTableBodyEndIgnore: Array<String> =
            arrayOf("body", "caption", "col", "colgroup", "html", "td", "th", "tr")
        val InRowMissing: Array<String> = arrayOf("caption", "col", "colgroup", "tbody", "tfoot", "thead", "tr")
        val InRowIgnore: Array<String> = arrayOf("body", "caption", "col", "colgroup", "html", "td", "th")
        val InTableEndIgnore: Array<String> = arrayOf("tbody", "tfoot", "thead")
        val InHeadNoscriptIgnore: Array<String> = arrayOf("head", "noscript")
        val InCaptionIgnore: Array<String> =
            arrayOf("body", "col", "colgroup", "html", "tbody", "td", "tfoot", "th", "thead", "tr")
        val InTemplateToHead: Array<String> = arrayOf(
            "base",
            "basefont",
            "bgsound",
            "link",
            "meta",
            "noframes",
            "script",
            "style",
            "template",
            "title",
        )
        val InTemplateToTable: Array<String> = arrayOf("caption", "colgroup", "tbody", "tfoot", "thead")
        val InForeignToHtml: Array<String> = arrayOf(
            "b",
            "big",
            "blockquote",
            "body",
            "br",
            "center",
            "code",
            "dd",
            "div",
            "dl",
            "dt",
            "em",
            "embed",
            "h1",
            "h2",
            "h3",
            "h4",
            "h5",
            "h6",
            "head",
            "hr",
            "i",
            "img",
            "li",
            "listing",
            "menu",
            "meta",
            "nobr",
            "ol",
            "p",
            "pre",
            "ruby",
            "s",
            "small",
            "span",
            "strike",
            "strong",
            "sub",
            "sup",
            "table",
            "tt",
            "u",
            "ul",
            "var",
        )
    }

    companion object {

        // The tokenizer batches text. Some insertion modes change at the first non-space character.
        private fun consumeLeadingSpace(t: Token, tb: HtmlTreeBuilder, ignore: Boolean = false): Boolean {
            if (t !is Token.Character) return false
            val data = t.getData()
            val end = data.indexOfFirst { !StringUtil.isWhitespace(it.code) }
            if (end == 0) return false
            if (!ignore) {
                if (end > 0) t.data(data.substring(0, end))
                tb.insertCharacterNode(t)
            }
            if (end < 0) return true
            t.data(data.substring(end))
            return false
        }

        private fun isWhitespace(t: Token): Boolean {
            if (t.isCharacter()) {
                val data: String = t.asCharacter().getData()
                return StringUtil.isBlank(data)
            }
            return false
        }

        private fun handleTextState(startTag: Token.StartTag, tb: HtmlTreeBuilder, state: TokeniserState?) {
            if (state != null) {
                tb.tokeniser?.transition(state)
            }
            tb.markInsertionMode()
            tb.transition(Text)
            tb.insertElementFor(startTag)
        }

        fun mergeAttributes(source: Token.StartTag, dest: Element?) {
            if (!source.hasAttributes()) return

            for (attr in source.attributes!!) { // only iterates public attributes
                val destAttrs = dest!!.attributes()
                if (!destAttrs.hasKey(attr.key)) {
                    destAttrs.put(attr)
                }
            }
        }
    }
}
