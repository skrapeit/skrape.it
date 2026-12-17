package it.skrape.internal.parser

import it.skrape.internal.parser.nodes.Document

/**
 * States and transition activations for the Tokeniser.
 */
internal enum class TokeniserState {
    Data {
        override fun read(t: Tokeniser, r: CharacterReader) {
            val text = r.consumeData()
            if (text.isNotEmpty()) t.emit(text)
            if (r.isEmpty()) return t.emit(Token.EOF())
            when (r.consume()) {
                '&' -> t.transition(CharacterReferenceInData)
                '<' -> {
                    t.transition(TagOpen)
                    // Diagnostics need a position update at every state boundary.
                    if (r.diagnostics == null) TagOpen.read(t, r)
                }
                NULL_CHAR -> t.emit(NULL_CHAR)
            }
        }
    },
    CharacterReferenceInData {
        // from & in data
        override fun read(t: Tokeniser, r: CharacterReader) {
            readCharRef(t, Data)
        }
    },
    Rcdata { // Rcdata has text with character references
        // / handles data in title, textarea etc
        override fun read(t: Tokeniser, r: CharacterReader) {
            if (r.isEmpty()) return t.emit(Token.EOF())
            when (r.current()) {
                '&' -> t.advanceTransition(CharacterReferenceInRcdata)
                '<' -> t.advanceTransition(RcdataLessthanSign)
                NULL_CHAR -> {
                    r.advance()
                    t.emit(REPLACEMENT_CHAR)
                }

                else -> {
                    val data: String = r.consumeData()
                    t.emit(data)
                }
            }
        }
    },
    CharacterReferenceInRcdata {
        override fun read(t: Tokeniser, r: CharacterReader) {
            readCharRef(t, Rcdata)
        }
    },
    Rawtext {
        override fun read(t: Tokeniser, r: CharacterReader) {
            readRawData(t, r, RawtextLessthanSign)
        }
    },
    ScriptData {
        override fun read(t: Tokeniser, r: CharacterReader) {
            readRawData(t, r, ScriptDataLessthanSign)
        }
    },
    PLAINTEXT {
        override fun read(t: Tokeniser, r: CharacterReader) {
            if (r.isEmpty()) return t.emit(Token.EOF())
            when (r.current()) {
                NULL_CHAR -> {
                    r.advance()
                    t.emit(REPLACEMENT_CHAR)
                }

                else -> {
                    val data: String = r.consumeTo(NULL_CHAR)
                    t.emit(data)
                }
            }
        }
    },
    TagOpen {
        // from < in data
        override fun read(t: Tokeniser, r: CharacterReader) {
            when (r.current()) {
                '!' -> t.advanceTransition(MarkupDeclarationOpen)
                '/' -> {
                    r.advance()
                    EndTagOpen.read(t, r)
                }
                '?' -> {
                    if (t.syntax == Document.OutputSettings.Syntax.XML) {
                        t.advanceTransition(MarkupProcessingOpen)
                    } else {
                        t.readProcessingInstruction()
                    }
                }

                else ->
                    if (r.matchesAsciiAlpha()) {
                        r.diagnostics?.startTag()
                        t.createTagPending(true)
                        TagName.read(t, r)
                    } else {
                        r.report(if (r.isEmpty()) "eof-before-tag-name" else "invalid-first-character-of-tag-name")
                        t.emit('<') // char that got us here
                        t.transition(Data)
                    }
            }
        }
    },
    EndTagOpen {
        override fun read(t: Tokeniser, r: CharacterReader) {
            if (r.isEmpty()) {
                r.report("eof-before-tag-name")
                t.emit("</")
                t.transition(Data)
            } else if (r.matchesAsciiAlpha()) {
                t.createTagPending(false)
                TagName.read(t, r)
            } else if (r.matches('>')) {
                r.report("missing-end-tag-name")
                t.advanceTransition(Data)
            } else {
                r.report("invalid-first-character-of-tag-name")
                t.createBogusCommentPending()
                t.transition(BogusComment)
            }
        }
    },
    TagName {
        // from < or </ in data, will have start or end tag pending
        override fun read(t: Tokeniser, r: CharacterReader) {
            // previous TagOpen state did NOT consume, will have a letter char in current
            val tagName: String = r.consumeTagName()
            t.tagPending.appendTagName(tagName)
            if (r.isEmpty()) {
                r.report("eof-in-tag")
                return t.transition(Data)
            }
            when (val c: Char = r.consume()) {
                '\t', '\n', '\r', '\u000c', ' ' -> t.transition(BeforeAttributeName)
                '/' -> t.transition(SelfClosingStartTag)
                '>' -> {
                    t.emitTagPending()
                    t.transition(Data)
                }

                NULL_CHAR -> t.tagPending.appendTagName(REPLACEMENT_STR)
                else -> t.tagPending.appendTagName(c)
            }
        }
    },
    RcdataLessthanSign {
        // from < in rcdata
        override fun read(t: Tokeniser, r: CharacterReader) {
            if (r.matches('/')) {
                t.createTempBuffer()
                t.advanceTransition(RCDATAEndTagOpen)
            } else {
                t.emit('<')
                t.transition(Rcdata)
            }
        }
    },
    RCDATAEndTagOpen {
        override fun read(t: Tokeniser, r: CharacterReader) {
            if (r.matchesAsciiAlpha()) {
                t.createTagPending(false)
                t.tagPending.appendTagName(r.current())
                t.dataBuffer.append(r.current())
                t.advanceTransition(RCDATAEndTagName)
            } else {
                t.emit("</")
                t.transition(Rcdata)
            }
        }
    },
    RCDATAEndTagName {
        override fun read(t: Tokeniser, r: CharacterReader) {
            if (r.matchesAsciiAlpha()) {
                val name: String = r.consumeTagName()
                t.tagPending.appendTagName(name)
                t.dataBuffer.append(name)
                return
            }
            val c: Char = r.consume()
            when (c) {
                '\t', '\n', '\r', '\u000c', ' ' ->
                    if (t.isAppropriateEndTagToken()) {
                        t.transition(
                            BeforeAttributeName,
                        )
                    } else {
                        anythingElse(t, r)
                    }

                '/' ->
                    if (t.isAppropriateEndTagToken()) {
                        t.transition(SelfClosingStartTag)
                    } else {
                        anythingElse(
                            t,
                            r,
                        )
                    }

                '>' ->
                    if (t.isAppropriateEndTagToken()) {
                        t.emitTagPending()
                        t.transition(Data)
                    } else {
                        anythingElse(t, r)
                    }

                else -> anythingElse(t, r)
            }
        }

        private fun anythingElse(t: Tokeniser, r: CharacterReader) {
            t.emit("</")
            t.emit(t.dataBuffer.value())
            r.unconsume()
            t.transition(Rcdata)
        }
    },
    RawtextLessthanSign {
        override fun read(t: Tokeniser, r: CharacterReader) {
            if (r.matches('/')) {
                t.createTempBuffer()
                t.advanceTransition(RawtextEndTagOpen)
            } else {
                t.emit('<')
                t.transition(Rawtext)
            }
        }
    },
    RawtextEndTagOpen {
        override fun read(t: Tokeniser, r: CharacterReader) {
            readEndTag(t, r, RawtextEndTagName, Rawtext)
        }
    },
    RawtextEndTagName {
        override fun read(t: Tokeniser, r: CharacterReader) {
            handleDataEndTag(t, r, Rawtext)
        }
    },
    ScriptDataLessthanSign {
        override fun read(t: Tokeniser, r: CharacterReader) {
            if (r.isEmpty()) {
                t.emit('<')
                return t.transition(Data)
            }
            when (r.consume()) {
                '/' -> {
                    t.createTempBuffer()
                    t.transition(ScriptDataEndTagOpen)
                }

                '!' -> {
                    t.emit("<!")
                    t.transition(ScriptDataEscapeStart)
                }

                else -> {
                    t.emit('<')
                    r.unconsume()
                    t.transition(ScriptData)
                }
            }
        }
    },
    ScriptDataEndTagOpen {
        override fun read(t: Tokeniser, r: CharacterReader) {
            readEndTag(t, r, ScriptDataEndTagName, ScriptData)
        }
    },
    ScriptDataEndTagName {
        override fun read(t: Tokeniser, r: CharacterReader) {
            handleDataEndTag(t, r, ScriptData)
        }
    },
    ScriptDataEscapeStart {
        override fun read(t: Tokeniser, r: CharacterReader) {
            if (r.matches('-')) {
                t.emit('-')
                t.advanceTransition(ScriptDataEscapeStartDash)
            } else {
                t.transition(ScriptData)
            }
        }
    },
    ScriptDataEscapeStartDash {
        override fun read(t: Tokeniser, r: CharacterReader) {
            if (r.matches('-')) {
                t.emit('-')
                t.advanceTransition(ScriptDataEscapedDashDash)
            } else {
                t.transition(ScriptData)
            }
        }
    },
    ScriptDataEscaped {
        override fun read(t: Tokeniser, r: CharacterReader) {
            if (r.isEmpty()) {
                r.report("eof-in-script-html-comment-like-text")
                t.transition(Data)
                return
            }
            when (r.current()) {
                '-' -> {
                    t.emit('-')
                    t.advanceTransition(ScriptDataEscapedDash)
                }

                '<' -> t.advanceTransition(ScriptDataEscapedLessthanSign)
                NULL_CHAR -> {
                    r.advance()
                    t.emit(REPLACEMENT_CHAR)
                }

                else -> {
                    val data: String = r.consumeToAny('-', '<', NULL_CHAR)
                    t.emit(data)
                }
            }
        }
    },
    ScriptDataEscapedDash {
        override fun read(t: Tokeniser, r: CharacterReader) {
            if (r.isEmpty()) {
                r.report("eof-in-script-html-comment-like-text")
                t.transition(Data)
                return
            }
            when (val c: Char = r.consume()) {
                '-' -> {
                    t.emit(c)
                    t.transition(ScriptDataEscapedDashDash)
                }

                '<' -> t.transition(ScriptDataEscapedLessthanSign)
                NULL_CHAR -> {
                    t.emit(REPLACEMENT_CHAR)
                    t.transition(ScriptDataEscaped)
                }

                else -> {
                    t.emit(c)
                    t.transition(ScriptDataEscaped)
                }
            }
        }
    },
    ScriptDataEscapedDashDash {
        override fun read(
            t: Tokeniser,
            r: CharacterReader,
        ) {
            if (r.isEmpty()) {
                r.report("eof-in-script-html-comment-like-text")
                t.transition(Data)
                return
            }
            when (val c: Char = r.consume()) {
                '-' -> t.emit(c)
                '<' -> t.transition(ScriptDataEscapedLessthanSign)
                '>' -> {
                    t.emit(c)
                    t.transition(ScriptData)
                }

                NULL_CHAR -> {
                    t.emit(REPLACEMENT_CHAR)
                    t.transition(ScriptDataEscaped)
                }

                else -> {
                    t.emit(c)
                    t.transition(ScriptDataEscaped)
                }
            }
        }
    },
    ScriptDataEscapedLessthanSign {
        override fun read(
            t: Tokeniser,
            r: CharacterReader,
        ) {
            if (r.matchesAsciiAlpha()) {
                t.createTempBuffer()
                t.dataBuffer.append(r.current())
                t.emit('<')
                t.emit(r.current())
                t.advanceTransition(ScriptDataDoubleEscapeStart)
            } else if (r.matches('/')) {
                t.createTempBuffer()
                t.advanceTransition(ScriptDataEscapedEndTagOpen)
            } else {
                t.emit('<')
                t.transition(ScriptDataEscaped)
            }
        }
    },
    ScriptDataEscapedEndTagOpen {
        override fun read(
            t: Tokeniser,
            r: CharacterReader,
        ) {
            if (r.matchesAsciiAlpha()) {
                t.createTagPending(false)
                t.tagPending.appendTagName(r.current())
                t.dataBuffer.append(r.current())
                t.advanceTransition(ScriptDataEscapedEndTagName)
            } else {
                t.emit("</")
                t.transition(ScriptDataEscaped)
            }
        }
    },
    ScriptDataEscapedEndTagName {
        override fun read(t: Tokeniser, r: CharacterReader) {
            handleDataEndTag(t, r, ScriptDataEscaped)
        }
    },
    ScriptDataDoubleEscapeStart {
        override fun read(t: Tokeniser, r: CharacterReader) {
            handleDataDoubleEscapeTag(t, r, ScriptDataDoubleEscaped, ScriptDataEscaped)
        }
    },
    ScriptDataDoubleEscaped {
        override fun read(t: Tokeniser, r: CharacterReader) {
            if (r.isEmpty()) {
                r.report("eof-in-script-html-comment-like-text")
                return t.transition(Data)
            }
            when (val c: Char = r.current()) {
                '-' -> {
                    t.emit(c)
                    t.advanceTransition(ScriptDataDoubleEscapedDash)
                }

                '<' -> {
                    t.emit(c)
                    t.advanceTransition(ScriptDataDoubleEscapedLessthanSign)
                }

                NULL_CHAR -> {
                    r.advance()
                    t.emit(REPLACEMENT_CHAR)
                }

                else -> {
                    val data: String = r.consumeToAny('-', '<', NULL_CHAR)
                    t.emit(data)
                }
            }
        }
    },
    ScriptDataDoubleEscapedDash {
        override fun read(t: Tokeniser, r: CharacterReader) {
            if (r.isEmpty()) {
                r.report("eof-in-script-html-comment-like-text")
                return t.transition(Data)
            }
            when (val c: Char = r.consume()) {
                '-' -> {
                    t.emit(c)
                    t.transition(ScriptDataDoubleEscapedDashDash)
                }

                '<' -> {
                    t.emit(c)
                    t.transition(ScriptDataDoubleEscapedLessthanSign)
                }

                NULL_CHAR -> {
                    t.emit(REPLACEMENT_CHAR)
                    t.transition(ScriptDataDoubleEscaped)
                }

                else -> {
                    t.emit(c)
                    t.transition(ScriptDataDoubleEscaped)
                }
            }
        }
    },
    ScriptDataDoubleEscapedDashDash {
        override fun read(t: Tokeniser, r: CharacterReader) {
            if (r.isEmpty()) {
                r.report("eof-in-script-html-comment-like-text")
                return t.transition(Data)
            }
            when (val c: Char = r.consume()) {
                '-' -> t.emit(c)
                '<' -> {
                    t.emit(c)
                    t.transition(ScriptDataDoubleEscapedLessthanSign)
                }

                '>' -> {
                    t.emit(c)
                    t.transition(ScriptData)
                }

                NULL_CHAR -> {
                    t.emit(REPLACEMENT_CHAR)
                    t.transition(ScriptDataDoubleEscaped)
                }

                else -> {
                    t.emit(c)
                    t.transition(ScriptDataDoubleEscaped)
                }
            }
        }
    },
    ScriptDataDoubleEscapedLessthanSign {
        override fun read(t: Tokeniser, r: CharacterReader) {
            if (r.matches('/')) {
                t.emit('/')
                t.createTempBuffer()
                t.advanceTransition(ScriptDataDoubleEscapeEnd)
            } else {
                t.transition(ScriptDataDoubleEscaped)
            }
        }
    },
    ScriptDataDoubleEscapeEnd {
        override fun read(t: Tokeniser, r: CharacterReader) {
            handleDataDoubleEscapeTag(t, r, ScriptDataEscaped, ScriptDataDoubleEscaped)
        }
    },
    BeforeAttributeName {
        override fun read(t: Tokeniser, r: CharacterReader) {
            if (r.isEmpty()) {
                r.report("eof-in-tag")
                return t.transition(Data)
            }
            when (val c = r.current()) {
                '\t', '\n', '\r', '\u000c', ' ' -> r.advance()
                '/' -> t.advanceTransition(SelfClosingStartTag)
                '>' -> {
                    r.advance()
                    t.emitTagPending()
                    t.transition(Data)
                }
                '"', '\'', '=' -> {
                    t.tagPending.newAttribute()
                    val code = if (c == '=') "unexpected-equals-sign-before-attribute-name"
                    else "unexpected-character-in-attribute-name"
                    r.report(code)
                    t.tagPending.appendAttributeName(c)
                    t.advanceTransition(AttributeName)
                }
                else -> {
                    if (c == '?' && t.tagPending is Token.XmlDecl) return r.advance()
                    t.tagPending.newAttribute()
                    t.transition(AttributeName)
                    if (r.diagnostics == null) AttributeName.read(t, r)
                }
            }
        }
    },
    AttributeName {
        // from before attribute name
        override fun read(t: Tokeniser, r: CharacterReader) {
            t.tagPending.appendAttributeName(r.consumeAttributeName())
            if (r.diagnostics != null) t.tagPending.checkDuplicate(r)

            if (r.isEmpty()) {
                r.report("eof-in-tag")
                return t.transition(Data)
            }
            when (val c: Char = r.consume()) {
                '\t', '\n', '\r', '\u000c', ' ' -> t.transition(AfterAttributeName)
                '/' -> t.transition(SelfClosingStartTag)
                '=' -> {
                    t.transition(BeforeAttributeValue)
                    if (r.diagnostics == null) BeforeAttributeValue.read(t, r)
                }
                '>' -> {
                    t.emitTagPending()
                    t.transition(Data)
                }

                '"', '\'', '<' -> {
                    r.report("unexpected-character-in-attribute-name", -1)
                    t.tagPending.appendAttributeName(c)
                }

                '?' -> {
                    if (t.syntax == Document.OutputSettings.Syntax.XML && t.tagPending is Token.XmlDecl) {
                        t.transition(AfterAttributeName)
                    } else {
                        t.tagPending.appendAttributeName(c)
                    }
                }

                else -> t.tagPending.appendAttributeName(c)
            }
        }
    },
    AfterAttributeName {
        override fun read(t: Tokeniser, r: CharacterReader) {
            if (r.isEmpty()) {
                r.report("eof-in-tag")
                return t.transition(Data)
            }
            when (val c: Char = r.consume()) {
                '\t', '\n', '\r', '\u000c', ' ' -> {}
                '/' -> t.transition(SelfClosingStartTag)
                '=' -> t.transition(BeforeAttributeValue)
                '>' -> {
                    t.emitTagPending()
                    t.transition(Data)
                }

                NULL_CHAR -> {
                    t.tagPending.newAttribute()
                    t.tagPending.appendAttributeName(TokeniserState.REPLACEMENT_CHAR)
                    t.transition(AttributeName)
                }

                '"', '\'', '<' -> {
                    t.tagPending.newAttribute()
                    r.report("unexpected-character-in-attribute-name", -1)
                    t.tagPending.appendAttributeName(c)
                    t.transition(AttributeName)
                }

                else -> {
                    t.tagPending.newAttribute()
                    r.unconsume()
                    t.transition(AttributeName)
                }
            }
        }
    },
    BeforeAttributeValue {
        override fun read(t: Tokeniser, r: CharacterReader) {
            if (r.isEmpty()) {
                r.report("eof-in-tag")
                return t.transition(Data)
            }
            when (val c: Char = r.consume()) {
                '\t', '\n', '\r', '\u000c', ' ' -> {}
                '"', '\'' -> {
                    t.transition(if (c == '"') AttributeValueDoubleQuoted else AttributeValueSingleQuoted)
                    if (r.diagnostics == null) readQuotedValue(t, r, c)
                }
                '&' -> {
                    r.unconsume()
                    t.transition(AttributeValueUnquoted)
                }


                NULL_CHAR -> {
                    t.tagPending.appendAttributeValue(TokeniserState.REPLACEMENT_CHAR)
                    t.transition(AttributeValueUnquoted)
                }

                '>' -> {
                    r.report("missing-attribute-value", -1)
                    t.emitTagPending()
                    t.transition(Data)
                }

                '<', '=', '`' -> {
                    r.report("unexpected-character-in-unquoted-attribute-value", -1)
                    t.tagPending.appendAttributeValue(c)
                    t.transition(AttributeValueUnquoted)
                }

                else -> {
                    r.unconsume()
                    t.transition(AttributeValueUnquoted)
                }
            }
        }
    },
    AttributeValueDoubleQuoted {
        override fun read(t: Tokeniser, r: CharacterReader) = readQuotedValue(t, r, '"')
    },
    AttributeValueSingleQuoted {
        override fun read(t: Tokeniser, r: CharacterReader) = readQuotedValue(t, r, '\'')
    },
    AttributeValueUnquoted {
        override fun read(t: Tokeniser, r: CharacterReader) {
            val value: String = r.consumeUnquotedValue()
            if (value.isNotEmpty()) t.tagPending.appendAttributeValue(value)

            if (r.isEmpty()) {
                r.report("eof-in-tag")
                return t.transition(Data)
            }
            when (val c: Char = r.consume()) {
                '\t', '\n', '\r', '\u000c', ' ' -> t.transition(BeforeAttributeName)
                '&' -> {
                    val ref: IntArray? = t.consumeCharacterReference('>', true)
                    if (ref != null) {
                        t.tagPending.appendAttributeValue(ref)
                    } else {
                        t.tagPending.appendAttributeValue('&')
                    }
                }

                '>' -> {
                    t.emitTagPending()
                    t.transition(Data)
                }

                NULL_CHAR -> {
                    t.tagPending.appendAttributeValue(TokeniserState.REPLACEMENT_CHAR)
                }

                '"', '\'', '<', '=', '`' -> {
                    r.report("unexpected-character-in-unquoted-attribute-value", -1)
                    t.tagPending.appendAttributeValue(c)
                }

                else -> t.tagPending.appendAttributeValue(c)
            }
        }
    }, // CharacterReferenceInAttributeValue state handled inline
    AfterAttributeValueQuoted {
        override fun read(t: Tokeniser, r: CharacterReader) {
            if (r.isEmpty()) {
                r.report("eof-in-tag")
                return t.transition(Data)
            }
            val c: Char = r.consume()
            when (c) {
                '\t', '\n', '\r', '\u000c', ' ' -> t.transition(BeforeAttributeName)
                '/' -> t.transition(SelfClosingStartTag)
                '>' -> {
                    t.emitTagPending()
                    t.transition(Data)
                }

                '?' -> { // Handle trailing ? in <?xml...?>
                    if (t.tagPending is Token.XmlDecl) {
                        // do nothing (break equivalent)
                    } else {
                        r.unconsume()
                        r.report("missing-whitespace-between-attributes")

                        t.transition(BeforeAttributeName)
                    }
                }

                else -> {
                    r.unconsume()
                    r.report("missing-whitespace-between-attributes")
                    t.transition(BeforeAttributeName)
                }
            }
        }
    },
    SelfClosingStartTag {
        override fun read(t: Tokeniser, r: CharacterReader) {
            if (r.isEmpty()) {
                r.report("eof-in-tag")
                return t.transition(Data)
            }
            val c: Char = r.consume()
            when (c) {
                '>' -> {
                    t.tagPending.selfClosing = true
                    t.emitTagPending()
                    t.transition(Data)
                }

                else -> {
                    r.unconsume()
                    r.report("unexpected-solidus-in-tag")
                    t.transition(BeforeAttributeName)
                }
            }
        }
    },
    BogusComment {
        override fun read(t: Tokeniser, r: CharacterReader) {
            t.commentPending.append(r.consumeTo('>').replace(NULL_CHAR, REPLACEMENT_CHAR))
            if (!r.isEmpty()) r.advance()
            t.emitCommentPending()
            t.transition(Data)
        }
    },
    MarkupDeclarationOpen { // from <!
        override fun read(t: Tokeniser, r: CharacterReader) {
            if (r.matchConsume("--")) {
                t.createCommentPending()
                t.transition(CommentStart)
            } else if (r.matchDoctypeKeyword("DOCTYPE")) {
                t.transition(Doctype)
            } else if (t.allowsCdata() && r.matchConsume("[CDATA[")) {
                t.createTempBuffer()
                t.transition(CdataSection)
            } else {
                if (t.syntax == Document.OutputSettings.Syntax.XML && r.matchesAsciiAlpha()) {
                    t.createXmlDeclPending(true)
                    t.transition(TagName) // treat <!ENTITY as XML Declaration, with tag-like handling
                } else {
                    if (r.matches("[CDATA[")) r.report("cdata-in-html-content", 6)
                    else r.report("incorrectly-opened-comment")
                    t.createBogusCommentPending()
                    t.transition(BogusComment)
                }
            }
        }
    },
    MarkupProcessingOpen { // From <? in syntax XML
        override fun read(t: Tokeniser, r: CharacterReader) {
            if (r.matchesAsciiAlpha()) {
                t.createXmlDeclPending(false)
                t.transition(TagName) // treat <?xml... as XML Declaration (processing instruction), with tag-like handling
            } else {
                t.createBogusCommentPending()
                t.commentPending.append('?') // push the ? to the start of the comment
                t.transition(BogusComment)
            }
        }
    },
    CommentStart {
        override fun read(t: Tokeniser, r: CharacterReader) {
            if (r.isEmpty()) {
                r.report("eof-in-comment")
                t.emitCommentPending()
                return t.transition(Data)
            }
            val c: Char = r.consume()
            when (c) {
                '-' -> t.transition(CommentStartDash)
                NULL_CHAR -> {
                    t.commentPending.append(REPLACEMENT_CHAR)
                    t.transition(Comment)
                }

                '>' -> {
                    r.report("abrupt-closing-of-empty-comment", -1)
                    t.emitCommentPending()
                    t.transition(Data)
                }

                else -> {
                    r.unconsume()
                    t.transition(Comment)
                }
            }
        }
    },
    CommentStartDash {
        override fun read(t: Tokeniser, r: CharacterReader) {
            when {
                r.matches('-') -> t.advanceTransition(CommentEnd)
                r.isEmpty() || r.matches('>') -> {
                    r.report(if (r.isEmpty()) "eof-in-comment" else "abrupt-closing-of-empty-comment")
                    if (!r.isEmpty()) r.advance()
                    t.emitCommentPending()
                    t.transition(Data)
                }
                else -> {
                    t.commentPending.append('-')
                    t.transition(Comment) // reconsume, including NUL replacement
                }
            }
        }
    },
    Comment {
        override fun read(t: Tokeniser, r: CharacterReader) {
            if (r.isEmpty()) {
                r.report("eof-in-comment")
                t.emitCommentPending()
                return t.transition(Data)
            }
            val c: Char = r.current()
            when (c) {
                '-' -> t.advanceTransition(CommentEndDash)
                NULL_CHAR -> {
                    r.advance()
                    t.commentPending.append(REPLACEMENT_CHAR)
                }

                else -> t.commentPending.append(r.consumeToAny('-', NULL_CHAR))
            }
        }
    },
    CommentEndDash {
        override fun read(t: Tokeniser, r: CharacterReader) {
            if (r.isEmpty()) {
                r.report("eof-in-comment")
                t.emitCommentPending()
                return t.transition(Data)
            }
            when (val c: Char = r.consume()) {
                '-' -> {
                    if (r.diagnostics != null && r.nestedCommentStart() && !r.isEmpty() && !r.matches('>')) {
                        r.report("nested-comment")
                    }
                    t.transition(CommentEnd)
                }
                NULL_CHAR -> {
                    t.commentPending.append('-').append(REPLACEMENT_CHAR)
                    t.transition(Comment)
                }

                else -> {
                    t.commentPending.append('-').append(c)
                    t.transition(Comment)
                }
            }
        }
    },
    CommentEnd {
        override fun read(t: Tokeniser, r: CharacterReader) {
            if (r.isEmpty()) {
                r.report("eof-in-comment")
                t.emitCommentPending()
                return t.transition(Data)
            }
            when (val c: Char = r.consume()) {
                '>' -> {
                    t.emitCommentPending()
                    t.transition(Data)
                }

                NULL_CHAR -> {
                    t.commentPending.append("--").append(REPLACEMENT_CHAR)
                    t.transition(Comment)
                }

                '!' -> t.transition(CommentEndBang)
                '-' -> t.commentPending.append('-')
                else -> {
                    t.commentPending.append("--").append(c)
                    t.transition(Comment)
                }
            }
        }
    },
    CommentEndBang {
        override fun read(t: Tokeniser, r: CharacterReader) {
            if (r.isEmpty()) {
                r.report("eof-in-comment")
                t.emitCommentPending()
                return t.transition(Data)
            }
            when (val c: Char = r.consume()) {
                '-' -> {
                    t.commentPending.append("--!")
                    t.transition(CommentEndDash)
                }

                '>' -> {
                    r.report("incorrectly-closed-comment", -1)
                    t.emitCommentPending()
                    t.transition(Data)
                }

                NULL_CHAR -> {
                    t.commentPending.append("--!").append(REPLACEMENT_CHAR)
                    t.transition(Comment)
                }

                else -> {
                    t.commentPending.append("--!").append(c)
                    t.transition(Comment)
                }
            }
        }
    },
    Doctype {
        override fun read(t: Tokeniser, r: CharacterReader) {
            t.createDoctypePending()
            t.doctypePending.readFrom(r, t.syntax)
            t.emitDoctypePending()
            t.transition(Data)
        }
    },
    CdataSection {
        override fun read(t: Tokeniser, r: CharacterReader) {
            val data: String = r.consumeTo("]]>")
            t.dataBuffer.append(data)
            if (r.isEmpty()) {
                r.diagnostics?.advanceTo(r.offset, cdata = true)
                r.report("eof-in-cdata")
            }
            if (r.matchConsume("]]>") || r.isEmpty()) {
                t.emit(Token.CData(t.dataBuffer.value()))
                t.transition(Data)
            } // otherwise, buffer underrun, stay in data section
        }
    },
    ;

    abstract fun read(t: Tokeniser, r: CharacterReader)

    companion object {
        const val NULL_CHAR: Char = '\u0000'

        private fun readQuotedValue(t: Tokeniser, r: CharacterReader, quote: Char) {
            val value = r.consumeAttributeQuoted(quote)
            val tag = t.tagPending
            if (value.isEmpty()) tag.setEmptyAttributeValue() else tag.appendAttributeValue(value)
            if (r.isEmpty()) {
                r.report("eof-in-tag")
                return t.transition(Data)
            }
            when (r.consume()) {
                quote -> t.transition(AfterAttributeValueQuoted)
                NULL_CHAR -> tag.appendAttributeValue(REPLACEMENT_CHAR)
                '&' -> {
                    val reference = t.consumeCharacterReference(quote, true)
                    if (reference == null) tag.appendAttributeValue('&') else tag.appendAttributeValue(reference)
                }
            }
        }

        private const val REPLACEMENT_CHAR: Char = Tokeniser.REPLACEMENT_CHAR
        private const val REPLACEMENT_STR: String = Tokeniser.REPLACEMENT_CHAR.toString()

        /**
         * Handles RawtextEndTagName, ScriptDataEndTagName, and ScriptDataEscapedEndTagName. Same body impl, just
         * different else exit transitions.
         */
        private fun handleDataEndTag(t: Tokeniser, r: CharacterReader, elseTransition: TokeniserState) {
            if (r.matchesAsciiAlpha()) {
                val name: String = r.consumeTagName()
                t.tagPending.appendTagName(name)
                t.dataBuffer.append(name)
                return
            }
            var needsExitTransition = false
            if (t.isAppropriateEndTagToken() && !r.isEmpty()) {
                when (val c: Char = r.consume()) {
                    '\t', '\n', '\r', '\u000c', ' ' -> t.transition(BeforeAttributeName)
                    '/' -> t.transition(SelfClosingStartTag)
                    '>' -> {
                        t.emitTagPending()
                        t.transition(Data)
                    }

                    else -> {
                        t.dataBuffer.append(c)
                        needsExitTransition = true
                    }
                }
            } else {
                needsExitTransition = true
            }
            if (needsExitTransition) {
                t.emit("</")
                t.emit(t.dataBuffer.value())
                t.transition(elseTransition)
            }
        }

        private fun readRawData(t: Tokeniser, r: CharacterReader, advance: TokeniserState) {
            if (r.isEmpty()) return t.emit(Token.EOF())
            when (r.current()) {
                '<' -> t.advanceTransition(advance)
                NULL_CHAR -> {
                    r.advance()
                    t.emit(REPLACEMENT_CHAR)
                }

                else -> {
                    val data: String = r.consumeRawData()
                    t.emit(data)
                }
            }
        }

        private fun readCharRef(t: Tokeniser, advance: TokeniserState) {
            val c: IntArray? = t.consumeCharacterReference(null, false)
            if (c == null) t.emit('&') else t.emit(c)
            t.transition(advance)
        }

        private fun readEndTag(t: Tokeniser, r: CharacterReader, a: TokeniserState, b: TokeniserState) {
            if (r.matchesAsciiAlpha()) {
                t.createTagPending(false)
                t.transition(a)
            } else {
                t.emit("</")
                t.transition(b)
            }
        }

        private fun handleDataDoubleEscapeTag(
            t: Tokeniser,
            r: CharacterReader,
            primary: TokeniserState,
            fallback: TokeniserState
        ) {
            if (r.matchesAsciiAlpha()) {
                val name: String = r.consumeLetterSequence()
                t.dataBuffer.append(name)
                t.emit(name)
                return
            }
            when (val c: Char = r.consume()) {
                '\t', '\n', '\r', '\u000c', ' ', '/', '>' -> {
                    if (t.dataBuffer.value().asciiLowercase() == "script") {
                        t.transition(primary)
                    } else {
                        t.transition(fallback)
                    }
                    t.emit(c)
                }

                else -> {
                    r.unconsume()
                    t.transition(fallback)
                }
            }
        }
    }
}
