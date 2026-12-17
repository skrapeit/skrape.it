package it.skrape.internal.parser

import it.skrape.internal.parser.nodes.*
import it.skrape.internal.parser.util.StringUtil

/**
 * The Tree Builder's current state. Each state embodies the processing for the state, and transitions to other states.
 */
internal enum class HtmlTreeBuilderState {
    Initial {
        override fun process(t: Token, tb: HtmlTreeBuilder): Boolean = when {
            isWhitespace(t) -> true
            t is Token.Comment -> tb.insertCommentNode(t)
            t is Token.Doctype -> {
                tb.doc.appendChild(t.toDocumentType())
                tb.doc.quirksMode = t.documentMode()
                tb.transition(BeforeHtml)
                true
            }
            else -> {
                tb.doc.quirksMode = Document.QuirksMode.QUIRKS
                tb.transition(BeforeHtml)
                tb.process(t)
            }
        }
    },
    BeforeHtml {
        override fun process(t: Token, tb: HtmlTreeBuilder): Boolean = when {
            t is Token.Doctype -> false
            t is Token.Comment -> tb.insertCommentNode(t)
            consumeLeadingSpace(t, tb, ignore = true) -> true
            t is Token.StartTag && t.normalName == "html" -> {
                tb.insertElementFor(t)
                tb.transition(BeforeHead)
                true
            }
            t is Token.EndTag && t.normalName !in Constants.BeforeHtmlToHead -> false
            else -> {
                tb.processStartTag("html")
                tb.transition(BeforeHead)
                tb.process(t)
            }
        }
    },
    BeforeHead {
        override fun process(t: Token, tb: HtmlTreeBuilder): Boolean = when {
            consumeLeadingSpace(t, tb, ignore = true) -> true
            t is Token.Comment -> tb.insertCommentNode(t)
            t is Token.Doctype -> false
            t is Token.StartTag && t.normalName == "html" -> InBody.process(t, tb)
            t is Token.StartTag && t.normalName == "head" -> {
                tb.headElement = tb.insertElementFor(t)
                tb.transition(InHead)
                true
            }
            t is Token.EndTag && t.normalName !in Constants.BeforeHtmlToHead -> false
            else -> {
                tb.processStartTag("head")
                tb.process(t)
            }
        }
    },
    InHead {
        override fun process(t: Token, tb: HtmlTreeBuilder): Boolean = when {
            consumeLeadingSpace(t, tb) -> true
            t is Token.Comment -> tb.insertCommentNode(t)
            t is Token.Doctype -> false
            t is Token.StartTag -> startTag(t, tb)
            t is Token.EndTag -> endTag(t, tb)
            else -> anythingElse(t, tb)
        }

        private fun startTag(t: Token.StartTag, tb: HtmlTreeBuilder): Boolean {
            return when (val name = t.normalName) {
                "html" -> InBody.process(t, tb)
                "meta", in Constants.InHeadEmpty -> {
                    val element = tb.insertEmptyElementFor(t)
                    if (name == "base" && element.hasAttr("href")) tb.maybeSetBaseUri(element)
                    true
                }
                "title", in Constants.InHeadRaw -> handleTextState(t, tb, tb.tagFor(t).textState())
                "noscript" -> {
                    if (tb.parser.scriptingEnabled) {
                        handleTextState(t, tb, TokeniserState.Rawtext)
                    } else {
                        tb.insertElementFor(t)
                        tb.transition(InHeadNoscript)
                        true
                    }
                }
                "script" -> handleTextState(t, tb, TokeniserState.ScriptData)
                "head" -> false
                "template" -> {
                    tb.insertElementFor(t)
                    tb.insertMarkerToFormattingElements()
                    tb.framesetOk = false
                    tb.transition(InTemplate)
                    tb.pushTemplateMode(InTemplate)
                    true
                }
                else -> anythingElse(t, tb)
            }
        }

        private fun endTag(t: Token.EndTag, tb: HtmlTreeBuilder): Boolean =
            when (val name = t.normalName) {
                "head" -> {
                    tb.pop()
                    tb.transition(AfterHead)
                    true
                }
                in Constants.InHeadEnd -> anythingElse(t, tb)
                "template" -> {
                    if (tb.onStack(name)) {
                        tb.generateImpliedEndTags(true)
                        tb.popStackToClose(name)
                        tb.clearFormattingElementsToLastMarker()
                        tb.popTemplateMode()
                        tb.resetInsertionMode()
                    }
                    true
                }
                else -> false
            }

        private fun anythingElse(t: Token, tb: HtmlTreeBuilder): Boolean {
            tb.processEndTag("head")
            return tb.process(t)
        }
    },
    InHeadNoscript {
        override fun process(t: Token, tb: HtmlTreeBuilder): Boolean = when {
            t is Token.Doctype -> true
            isWhitespace(t) || t is Token.Comment -> tb.process(t, InHead)
            t is Token.StartTag -> when (t.normalName) {
                "html" -> tb.process(t, InBody)
                in Constants.InHeadNoScriptHead -> tb.process(t, InHead)
                in Constants.InHeadNoscriptIgnore -> false
                else -> anythingElse(t, tb)
            }
            t is Token.EndTag -> when (t.normalName) {
                "noscript" -> {
                    tb.pop()
                    tb.transition(InHead)
                    true
                }
                "br" -> anythingElse(t, tb)
                else -> false
            }
            else -> anythingElse(t, tb)
        }

        private fun anythingElse(t: Token, tb: HtmlTreeBuilder): Boolean {
            tb.pop()
            tb.transition(InHead)
            return tb.process(t)
        }
    },
    AfterHead {
        override fun process(t: Token, tb: HtmlTreeBuilder): Boolean = when {
            consumeLeadingSpace(t, tb) -> true
            t is Token.Comment -> tb.insertCommentNode(t)
            t is Token.Doctype -> true
            t is Token.StartTag -> startTag(t, tb)
            t is Token.EndTag && t.normalName == "template" -> tb.process(t, InHead)
            t is Token.EndTag && t.normalName !in Constants.AfterHeadBody -> false
            else -> anythingElse(t, tb)
        }

        private fun startTag(t: Token.StartTag, tb: HtmlTreeBuilder): Boolean = when (t.normalName) {
            "html" -> tb.process(t, InBody)
            "body" -> {
                tb.insertElementFor(t)
                tb.framesetOk = false
                tb.transition(InBody)
                true
            }
            "frameset" -> {
                tb.insertElementFor(t)
                tb.transition(InFrameset)
                true
            }
            in Constants.InBodyStartToHead -> {
                val head = checkNotNull(tb.headElement)
                tb.push(head)
                tb.process(t, InHead)
                tb.removeFromStack(head)
                true
            }
            "head" -> false
            else -> anythingElse(t, tb)
        }

        private fun anythingElse(t: Token, tb: HtmlTreeBuilder): Boolean {
            tb.processStartTag("body")
            tb.framesetOk = true
            return tb.process(t)
        }
    },
    InBody {
        override fun process(t: Token, tb: HtmlTreeBuilder): Boolean = when (t) {
            is Token.Character -> {
                t.normalizeNulls(false)
                if (t.getData().isNotEmpty()) {
                    if (tb.framesetOk && !isWhitespace(t)) tb.framesetOk = false
                    tb.reconstructFormattingElements()
                    tb.insertCharacterToElement(t, tb.currentElement())
                }
                true
            }
            is Token.Comment -> tb.insertCommentNode(t)
            is Token.Doctype -> false
            is Token.StartTag -> tb.startInBody(t)
            is Token.EndTag -> tb.endInBody(t)
            is Token.EOF -> tb.templateModeSize() == 0 || tb.process(t, InTemplate)
            else -> error("Unexpected token $t")
        }

    },
    Text {
        // in script, style etc. normally treated as data tags
        override fun process(t: Token, tb: HtmlTreeBuilder): Boolean {
            if (t is Token.Character) {
                tb.insertCharacterNode(t)
            } else if (t is Token.EOF) {
                // if current node is script: already started
                tb.pop()
                tb.restoreInsertionMode()
                if (tb.state === Text)  // stack is such that we couldn't transition out; just close
                    tb.transition(InBody)
                return tb.process(t)
            } else if (t is Token.EndTag) {
                val closed = tb.pop()
                tb.restoreInsertionMode()
                if (closed.elementIs("script", Parser.NAMESPACE_HTML)) tb.runScript(closed)
            }
            return true
        }
    },
    InTable {
        override fun process(t: Token, tb: HtmlTreeBuilder): Boolean = when (t) {
            is Token.Character -> if (tb.currentElement().normalName() in Constants.InTableFoster) {
                tb.resetPendingTableCharacters()
                tb.markInsertionMode()
                tb.transition(InTableText)
                tb.process(t)
            } else {
                foster(t, tb)
            }
            is Token.Comment -> tb.insertCommentNode(t)
            is Token.Doctype -> false
            is Token.StartTag -> startTag(t, tb)
            is Token.EndTag -> endTag(t, tb)
            is Token.EOF -> true
            else -> foster(t, tb)
        }

        private fun startTag(t: Token.StartTag, tb: HtmlTreeBuilder): Boolean =
            when (val name = t.normalName) {
                "caption" -> openSection(t, tb, InCaption)
                "colgroup" -> openSection(t, tb, InColumnGroup)
                in Constants.InTableToBody -> openSection(t, tb, InTableBody)
                "col", in Constants.InTableAddBody -> {
                    tb.clearStackToTableContext()
                    tb.processStartTag(if (name == "col") "colgroup" else "tbody")
                    tb.process(t)
                }
                "table" -> nestedTable(t, tb)
                in Constants.InTableToHead -> tb.process(t, InHead)
                "input" -> if (t.attributes?.get("type").equals("hidden", ignoreCase = true)) {
                    tb.insertEmptyElementFor(t)
                    true
                } else {
                    foster(t, tb)
                }
                "form" -> if (tb.formElement != null && tb.templateModeSize() == 0) false else {
                    tb.insertFormElement(t, onStack = false)
                    true
                }
                else -> foster(t, tb)
            }

        private fun openSection(tag: Token.StartTag, tb: HtmlTreeBuilder, mode: HtmlTreeBuilderState): Boolean {
            tb.clearStackToTableContext()
            if (mode == InCaption) tb.insertMarkerToFormattingElements()
            tb.insertElementFor(tag)
            tb.transition(mode)
            return true
        }

        private fun nestedTable(tag: Token.StartTag, tb: HtmlTreeBuilder): Boolean {
            if (!tb.inTableScope("table")) return false
            tb.popStackToClose("table")
            return if (tb.resetInsertionMode()) {
                tb.process(tag)
            } else {
                // A fragment can stay in table mode. Avoid reprocessing the same token indefinitely.
                tb.insertElementFor(tag)
                true
            }
        }

        private fun endTag(t: Token.EndTag, tb: HtmlTreeBuilder): Boolean = when (t.normalName) {
            "table" -> if (!tb.inTableScope("table")) false else {
                tb.popStackToClose("table")
                tb.resetInsertionMode()
                true
            }
            in Constants.InTableEndErr -> false
            "template" -> tb.process(t, InHead)
            else -> foster(t, tb)
        }

        private fun foster(t: Token, tb: HtmlTreeBuilder): Boolean {
            tb.processWithFosterParenting(t)
            return true
        }
    },
    InTableText {
        override fun process(t: Token, tb: HtmlTreeBuilder): Boolean {
            if (t is Token.Character) {
                tb.addPendingTableCharacters(t)
                return true
            }
            val saved = tb.currentToken
            for (text in tb.tableCharacters) {
                tb.currentToken = text
                when {
                    isWhitespace(text) -> tb.insertCharacterNode(text)
                    tb.currentElement().normalName() in Constants.InTableFoster -> tb.processWithFosterParenting(text)
                    else -> tb.process(text, InBody)
                }
            }
            tb.currentToken = saved
            tb.resetPendingTableCharacters()
            tb.restoreInsertionMode()
            return tb.process(t)
        }
    },
    InCaption {
        override fun process(t: Token, tb: HtmlTreeBuilder): Boolean = when {
            t is Token.EndTag && t.normalName == "caption" -> closeCaption(tb)
            t is Token.StartTag && t.normalName in Constants.InCellCol -> closeCaption(tb) && tb.process(t, InTable)
            t is Token.EndTag && t.normalName == "table" -> closeCaption(tb) && tb.process(t, InTable)
            t is Token.EndTag && t.normalName in Constants.InCaptionIgnore -> false
            else -> tb.process(t, InBody)
        }

        private fun closeCaption(tb: HtmlTreeBuilder): Boolean {
            if (!tb.inTableScope("caption")) return false
            tb.generateImpliedEndTags()
            tb.popStackToClose("caption")
            tb.clearFormattingElementsToLastMarker()
            tb.transition(InTable)
            return true
        }
    },
    InColumnGroup {
        override fun process(t: Token, tb: HtmlTreeBuilder): Boolean = when {
            consumeLeadingSpace(t, tb) -> true
            t is Token.Comment -> tb.insertCommentNode(t)
            t is Token.Doctype -> true
            t is Token.StartTag && t.normalName == "html" -> tb.process(t, InBody)
            t is Token.StartTag && t.normalName == "col" -> {
                tb.insertEmptyElementFor(t)
                true
            }
            t is Token.Tag && t.normalName == "template" -> tb.process(t, InHead)
            t is Token.EOF && tb.currentElementIs("html") -> true
            else -> closeGroup(t, tb)
        }

        private fun closeGroup(t: Token, tb: HtmlTreeBuilder): Boolean {
            if (!tb.currentElementIs("colgroup")) return false
            tb.pop()
            tb.transition(InTable)
            return t is Token.EndTag && t.normalName == "colgroup" || tb.process(t)
        }
    },
    InTableBody {
        override fun process(t: Token, tb: HtmlTreeBuilder): Boolean = when (t) {
            is Token.StartTag -> when (t.normalName) {
                "tr" -> {
                    tb.clearStackToTableBodyContext()
                    tb.insertElementFor(t)
                    tb.transition(InRow)
                    true
                }
                in Constants.InCellNames -> {
                    tb.processStartTag("tr")
                    tb.process(t)
                }
                in Constants.InTableBodyExit -> exitTableBody(t, tb)
                else -> tb.process(t, InTable)
            }
            is Token.EndTag -> when (val name = t.normalName) {
                in Constants.InTableEndIgnore -> closeSection(name, tb)
                "table" -> exitTableBody(t, tb)
                in Constants.InTableBodyEndIgnore -> false
                else -> tb.process(t, InTable)
            }
            else -> tb.process(t, InTable)
        }

        private fun closeSection(name: String, tb: HtmlTreeBuilder): Boolean {
            if (!tb.inTableScope(name)) return false
            tb.clearStackToTableBodyContext()
            tb.pop()
            tb.transition(InTable)
            return true
        }

        private fun exitTableBody(t: Token, tb: HtmlTreeBuilder): Boolean {
            if (Constants.InTableToBody.none { tb.inTableScope(it) }) return false
            tb.clearStackToTableBodyContext()
            tb.processEndTag(tb.currentElement().normalName())
            return tb.process(t)
        }
    },
    InRow {
        override fun process(t: Token, tb: HtmlTreeBuilder): Boolean = when (t) {
            is Token.StartTag -> when (t.normalName) {
                in Constants.InCellNames -> {
                    tb.clearStackToTableRowContext()
                    tb.insertElementFor(t)
                    tb.transition(InCell)
                    tb.insertMarkerToFormattingElements()
                    true
                }
                in Constants.InRowMissing -> closeRow(tb) && tb.process(t)
                else -> tb.process(t, InTable)
            }
            is Token.EndTag -> endTag(t, tb)
            else -> tb.process(t, InTable)
        }

        private fun endTag(t: Token.EndTag, tb: HtmlTreeBuilder): Boolean =
            when (val name = t.normalName) {
                "tr" -> closeRow(tb)
                "table" -> closeRow(tb) && tb.process(t)
                in Constants.InTableToBody -> tb.inTableScope(name) && closeRow(tb) && tb.process(t)
                in Constants.InRowIgnore -> false
                else -> tb.process(t, InTable)
            }

        private fun closeRow(tb: HtmlTreeBuilder): Boolean {
            if (!tb.inTableScope("tr")) return false
            tb.clearStackToTableRowContext()
            tb.pop()
            tb.transition(InTableBody)
            return true
        }
    },
    InCell {
        override fun process(t: Token, tb: HtmlTreeBuilder): Boolean = when {
            t is Token.EndTag -> when (val name = t.normalName) {
                in Constants.InCellNames -> closeCell(name, tb)
                in Constants.InCellBody -> false
                in Constants.InCellTable -> tb.inTableScope(name) && closeAndReprocess(t, tb)
                else -> tb.process(t, InBody)
            }
            t is Token.StartTag && t.normalName in Constants.InCellCol -> closeAndReprocess(t, tb)
            else -> tb.process(t, InBody)
        }

        private fun closeCell(name: String, tb: HtmlTreeBuilder): Boolean {
            val present = tb.inTableScope(name)
            if (present) {
                tb.generateImpliedEndTags()
                tb.popStackToClose(name)
                tb.clearFormattingElementsToLastMarker()
            }
            tb.transition(InRow)
            return present
        }

        private fun closeAndReprocess(t: Token, tb: HtmlTreeBuilder): Boolean {
            val name = Constants.InCellNames.firstOrNull { tb.inTableScope(it) } ?: return false
            tb.processEndTag(name)
            return tb.process(t)
        }
    },
    InTemplate {
        override fun process(t: Token, tb: HtmlTreeBuilder): Boolean = when (t) {
            is Token.Character, is Token.Comment, is Token.Doctype -> tb.process(t, InBody)
            is Token.StartTag -> startTag(t, tb)
            is Token.EndTag -> t.normalName == "template" && tb.process(t, InHead)
            is Token.EOF -> true
            else -> error("Unexpected token $t")
        }

        private fun startTag(tag: Token.StartTag, tb: HtmlTreeBuilder): Boolean {
            val mode = when (tag.normalName) {
                in Constants.InTemplateToHead -> return tb.process(tag, InHead)
                in Constants.InTemplateToTable -> InTable
                "col" -> InColumnGroup
                "tr" -> InTableBody
                "td", "th" -> InRow
                else -> InBody
            }
            tb.popTemplateMode()
            tb.pushTemplateMode(mode)
            tb.transition(mode)
            return tb.process(tag)
        }
    },
    AfterBody {
        override fun process(t: Token, tb: HtmlTreeBuilder): Boolean = when {
            isWhitespace(t) -> tb.process(t, InBody)
            t is Token.Comment -> tb.insertCommentNode(t)
            t is Token.Doctype -> false
            t is Token.StartTag && t.normalName == "html" -> tb.process(t, InBody)
            t is Token.EndTag && t.normalName == "html" -> {
                if (!tb.isFragmentParsing) tb.transition(AfterAfterBody)
                !tb.isFragmentParsing
            }
            t is Token.EOF -> true
            else -> {
                tb.resetBody()
                tb.process(t)
            }
        }
    },
    InFrameset {
        override fun process(t: Token, tb: HtmlTreeBuilder): Boolean = when (t) {
            is Token.Character -> insertFrameSpace(t, tb)
            is Token.Comment -> tb.insertCommentNode(t)
            is Token.StartTag -> when (t.normalName) {
                "html" -> tb.process(t, InBody)
                "frameset" -> {
                    tb.insertElementFor(t)
                    true
                }
                "frame" -> {
                    tb.insertEmptyElementFor(t)
                    true
                }
                "noframes" -> tb.process(t, InHead)
                else -> false
            }
            is Token.EndTag -> t.normalName == "frameset" && closeFrameset(tb)
            is Token.EOF -> true
            else -> false
        }

        private fun closeFrameset(tb: HtmlTreeBuilder): Boolean {
            if (!tb.currentElementIs("frameset")) return false
            tb.pop()
            if (!tb.isFragmentParsing && !tb.currentElementIs("frameset")) tb.transition(AfterFrameset)
            return true
        }
    },
    AfterFrameset {
        override fun process(t: Token, tb: HtmlTreeBuilder): Boolean = when {
            t is Token.Character -> insertFrameSpace(t, tb)
            t is Token.Comment -> tb.insertCommentNode(t)
            t is Token.StartTag && t.normalName == "html" -> tb.process(t, InBody)
            t is Token.EndTag && t.normalName == "html" -> {
                tb.transition(AfterAfterFrameset)
                true
            }
            t is Token.StartTag && t.normalName == "noframes" -> tb.process(t, InHead)
            else -> t is Token.EOF
        }
    },
    AfterAfterBody {
        override fun process(t: Token, tb: HtmlTreeBuilder): Boolean = when {
            t is Token.Comment -> tb.insertCommentNode(t)
            isBodyToken(t) -> tb.process(t, InBody)
            t is Token.EOF -> true
            else -> {
                tb.resetBody()
                tb.process(t)
            }
        }
    },
    AfterAfterFrameset {
        override fun process(t: Token, tb: HtmlTreeBuilder): Boolean = when {
            t is Token.Comment -> tb.insertCommentNode(t)
            isBodyToken(t) -> tb.process(t, InBody)
            t is Token.StartTag && t.normalName == "noframes" -> tb.process(t, InHead)
            else -> t is Token.EOF
        }
    },
    ForeignContent {
        override fun process(t: Token, tb: HtmlTreeBuilder): Boolean = when (t) {
            is Token.Character -> {
                if (t.getData().any { it != TokeniserState.NULL_CHAR && !StringUtil.isWhitespace(it.code) }) {
                    tb.framesetOk = false
                }
                tb.insertCharacterNode(t, replace = true)
                true
            }
            is Token.Comment -> tb.insertCommentNode(t)
            is Token.StartTag -> startTag(t, tb)
            is Token.EndTag -> endTag(t, tb)
            is Token.Doctype, is Token.EOF -> true
            else -> error("Unexpected token $t")
        }

        private fun startTag(tag: Token.StartTag, tb: HtmlTreeBuilder): Boolean {
            val name = tag.normalName
            val htmlFont = name == "font" && fontAttributes.any(tag::hasAttributeIgnoreCase)
            if (name in Constants.InForeignToHtml || htmlFont) return exitForeignContent(tag, tb)
            val namespace = tb.adjustedCurrentElement().tag.namespace
            tb.insertForeignElementFor(tag, namespace)
            val state = tb.tagFor(tag.name, name, namespace, tb.settings).textState()
            if (state != null) tb.tokeniser.transition(if (name == "script") TokeniserState.ScriptData else state)
            return true
        }

        private fun endTag(tag: Token.EndTag, tb: HtmlTreeBuilder): Boolean = when {
            tag.normalName == "br" || tag.normalName == "p" -> exitForeignContent(tag, tb)
            tag.normalName == "script" && tb.currentElementIs("script", Parser.NAMESPACE_SVG) -> {
                tb.pop()
                true
            }
            else -> closeForeignElement(tag, tb)
        }

        private fun closeForeignElement(tag: Token.EndTag, tb: HtmlTreeBuilder): Boolean {
            val stack = tb.openElements
            for (i in stack.lastIndex downTo 1) {
                val element = stack[i]
                if (element.nameIs(tag.normalName)) {
                    tb.popStackToCloseAnyNamespace(element.normalName())
                    break
                }
                if (stack[i - 1].tag.namespace == Parser.NAMESPACE_HTML) return processAsHtml(tag, tb)
            }
            return true
        }

        private fun exitForeignContent(t: Token, tb: HtmlTreeBuilder): Boolean {
            while (tb.openElements.isNotEmpty()) {
                val node = tb.currentElement()
                if (node.tag.namespace == Parser.NAMESPACE_HTML ||
                    HtmlTreeBuilder.isHtmlIntegration(node) || HtmlTreeBuilder.isMathmlTextIntegration(node)
                ) break
                tb.pop()
            }
            return processAsHtml(t, tb)
        }

        fun processAsHtml(t: Token, tb: HtmlTreeBuilder): Boolean {
            return tb.state.process(t, tb)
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

        private val fontAttributes = listOf("color", "face", "size")

        private fun insertFrameSpace(t: Token.Character, tb: HtmlTreeBuilder): Boolean {
            val space = t.getData().filter { StringUtil.isWhitespace(it.code) }
            if (space.isNotEmpty()) tb.insertCharacterNode(t.data(space))
            return true
        }

        private fun isBodyToken(t: Token): Boolean =
            t is Token.Doctype || isWhitespace(t) || isHtmlStart(t)

        private fun isHtmlStart(t: Token) = t is Token.StartTag && t.normalName == "html"

        // The tokenizer batches text. Some insertion modes change at the first non-space character.
        private fun consumeLeadingSpace(t: Token, tb: HtmlTreeBuilder, ignore: Boolean = false): Boolean {
            if (t !is Token.Character) return false
            val data = t.getData()
            val end = data.indexOfFirst { !StringUtil.isWhitespace(it.code) }
            if (end != 0 && !ignore) {
                if (end > 0) t.data(data.substring(0, end))
                tb.insertCharacterNode(t)
            }
            if (end > 0) t.data(data.substring(end))
            return end < 0
        }

        private fun isWhitespace(t: Token): Boolean = t is Token.Character && StringUtil.isBlank(t.getData())

        internal fun handleTextState(startTag: Token.StartTag, tb: HtmlTreeBuilder, state: TokeniserState?): Boolean {
            if (state != null) {
                tb.tokeniser.transition(state)
            }
            tb.markInsertionMode()
            tb.transition(Text)
            tb.insertElementFor(startTag)
            return true
        }

        fun mergeAttributes(source: Token.StartTag, dest: Element?) {
            val incoming = source.attributes ?: return
            val attributes = checkNotNull(dest).attributes()
            for (attribute in incoming) {
                if (!attributes.hasKey(attribute.key)) attributes.put(attribute)
            }
        }
    }
}
