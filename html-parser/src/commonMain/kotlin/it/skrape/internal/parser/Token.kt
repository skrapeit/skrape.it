package it.skrape.internal.parser

import it.skrape.internal.parser.nodes.Attributes

/** Mutable tokens belong to one parse and reset before reuse. */
internal abstract class Token private constructor(val type: TokenType) {
    open fun reset(): Token = this

    class Doctype : Token(TokenType.Doctype) {
        val name: TokenData = TokenData()
        var pubSysKey: String? = null
        val publicIdentifier: TokenData = TokenData()
        val systemIdentifier: TokenData = TokenData()
        internal var unclosedIdentifier: TokenData? = null
        var forceQuirks: Boolean = false

        override fun reset(): Token {
            super.reset()
            name.reset()
            pubSysKey = null
            publicIdentifier.reset()
            systemIdentifier.reset()
            unclosedIdentifier = null
            forceQuirks = false
            return this
        }

        fun getName(): String = name.value()

        fun getPublicIdentifier(): String = publicIdentifier.value()

        fun getSystemIdentifier(): String = systemIdentifier.value()

        override fun toString(): String = "<!doctype ${getName()}>"
    }

    abstract class Tag(type: TokenType, private val treeBuilder: TreeBuilder) : Token(type) {
        private var tagName = ""
        internal var normalName: String? = null
            private set
        var selfClosing: Boolean = false

        var attributes: Attributes? = null

        private val attrName = TokenData()
        private var indexedNames: MutableSet<String>? = null
        private val attrValue = TokenData()
        private var hasEmptyAttrValue = false // distinguish boolean attribute from empty string value

        override fun reset(): Tag {
            super.reset()
            tagName = ""
            normalName = null
            selfClosing = false
            attributes = null
            indexedNames = null
            resetPendingAttr()
            return this
        }

        private fun resetPendingAttr() {
            attrName.reset()
            attrValue.reset()
            hasEmptyAttrValue = false
        }

        fun newAttribute() {
            if (!attrName.hasData()) return
            val attrs = attributes ?: Attributes().also { attributes = it }
            if (treeBuilder is HtmlTreeBuilder || attrs.size() < MAX_XML_ATTRIBUTES) {
                if (treeBuilder is HtmlTreeBuilder && indexedNames == null && attrs.size() >= INDEX_THRESHOLD) {
                    // Switch once to linear-time duplicate filtering for unusually wide HTML tags.
                    attrs.deduplicate(ParseSettings.preserveCase)
                    indexedNames = attrs.mapTo(mutableSetOf()) { it.key }
                }
                val raw = attrName.value()
                val name = if (treeBuilder is HtmlTreeBuilder) raw.asciiLowercase() else raw.trim { it <= ' ' }
                if (name.isNotEmpty() && indexedNames?.add(name) != false) {
                    val value = when {
                        attrValue.hasData() -> attrValue.value()
                        hasEmptyAttrValue -> ""
                        else -> null
                    }
                    attrs.add(name, value)
                }
            }
            resetPendingAttr()
        }

        internal fun checkDuplicate(reader: CharacterReader) {
            if (!attrName.hasData()) return
            if (!reader.isEmpty() && !reader.matchesAny(' ', '\t', '\n', '\r', '\u000c', '/', '=', '>')) return
            val key = attrName.value().asciiLowercase()
            if ((indexedNames?.contains(key) ?: attributes?.hasKey(key)) == true) {
                reader.report("duplicate-attribute")
            }
        }

        fun hasAttributes(): Boolean = attributes != null

        fun hasAttributeIgnoreCase(key: String): Boolean = attributes?.hasKeyIgnoreCase(key) == true

        fun finaliseTag() {
            if (attrName.hasData()) newAttribute()
            if (treeBuilder is HtmlTreeBuilder) {
                // Fold before emission. After ASCII folding, duplicates require exact comparison.
                tagName = checkNotNull(normalName)
                if (indexedNames == null) attributes?.deduplicate(ParseSettings.preserveCase)
            }
        }

        fun name(): String = tagName

        fun retrieveNormalName(): String = checkNotNull(normalName)

        fun toStringName(): String = tagName.ifEmpty { "[unset]" }

        fun name(name: String): Tag = apply {
            tagName = name
            normalName = ParseSettings.normalName(name)
        }

        // Ordinary tags arrive in a single run. An RCDATA or script end tag may have a prefix.
        fun appendTagName(part: String) {
            val text = part.replace(TokeniserState.NULL_CHAR, Tokeniser.REPLACEMENT_CHAR)
            tagName = if (tagName.isEmpty()) text else tagName + text
            normalName = if (treeBuilder is HtmlTreeBuilder) {
                tagName.asciiLowercase()
            } else {
                ParseSettings.normalName(tagName)
            }
        }

        fun appendTagName(char: Char) = appendTagName(char.toString())

        fun appendAttributeName(append: String) {
            attrName.append(append.replace(TokeniserState.NULL_CHAR, Tokeniser.REPLACEMENT_CHAR))
        }

        fun appendAttributeName(append: Char) {
            attrName.append(append)
        }

        fun appendAttributeValue(append: String) {
            attrValue.append(append)
        }

        fun appendAttributeValue(append: Char) {
            attrValue.append(append)
        }

        fun appendAttributeValue(appendCodepoints: IntArray) {
            for (codepoint in appendCodepoints) {
                attrValue.appendCodePoint(codepoint)
            }
        }

        fun setEmptyAttributeValue() {
            hasEmptyAttrValue = true
        }

        abstract override fun toString(): String

        companion object {
            private const val INDEX_THRESHOLD = 64
            private const val MAX_XML_ATTRIBUTES = 512
        }
    }

    class StartTag(treeBuilder: TreeBuilder) : Tag(TokenType.StartTag, treeBuilder) {
        override fun toString(): String {
            val closer = if (selfClosing) "/>" else ">"
            return if (attributes?.isEmpty() == false) {
                "<${toStringName()} $attributes$closer"
            } else {
                "<${toStringName()}$closer"
            }
        }
    }

    class EndTag(treeBuilder: TreeBuilder) : Tag(TokenType.EndTag, treeBuilder) {
        override fun toString(): String = "</${toStringName()}>"
    }

    internal class ProcessingInstruction(val target: String, val data: String) : Token(TokenType.ProcessingInstruction)

    class Comment : Token(TokenType.Comment) {
        private val data = TokenData()
        var bogus: Boolean = false

        override fun reset(): Token {
            super.reset()
            data.reset()
            bogus = false
            return this
        }

        fun getData(): String = data.value()

        fun append(append: String): Comment {
            data.append(append)
            return this
        }

        fun append(append: Char): Comment {
            data.append(append)
            return this
        }

        override fun toString(): String = "<!--${getData()}-->"
    }

    open class Character() : Token(TokenType.Character) {
        val data: TokenData = TokenData()

        /** Deep copy */
        constructor(source: Character) : this() {
            this.data.set(source.data.value())
        }

        override fun reset(): Token {
            super.reset()
            data.reset()
            return this
        }

        fun data(str: String): Character {
            this.data.set(str)
            return this
        }

        fun append(str: String): Character {
            data.append(str)
            return this
        }

        fun getData(): String = data.value()

        override fun toString(): String = getData()

        /**
         * Normalize null chars in the data. If replace is true, replaces with the replacement char; if false, removes.
         */
        fun normalizeNulls(replace: Boolean) {
            var data = this.data.value()
            if (data.indexOf(TokeniserState.NULL_CHAR) == -1) return

            data = if (replace) {
                data.replace(TokeniserState.NULL_CHAR, Tokeniser.REPLACEMENT_CHAR)
            } else {
                data.replace(NULL_STRING, "")
            }
            this.data.set(data)
        }

        companion object {
            private const val NULL_STRING: String = TokeniserState.NULL_CHAR.toString()
        }
    }

    internal class CData(data: String) : Character() {
        init {
            this.data(data)
        }

        override fun toString(): String = "<![CDATA[$data]]>"
    }

    /**
     * XmlDeclaration - extends Tag for pseudo attribute support
     */
    class XmlDecl(treeBuilder: TreeBuilder) : Tag(TokenType.XmlDecl, treeBuilder) {
        var isDeclaration: Boolean = true // <!..>, or <?...?> if false (a processing instruction)

        override fun reset(): XmlDecl {
            super.reset()
            isDeclaration = true
            return this
        }

        override fun toString(): String {
            val open = if (isDeclaration) "<!" else "<?"
            val close = if (isDeclaration) ">" else "?>"
            return if (attributes?.isEmpty() == false)
                "$open${toStringName()} ${attributes}$close"
            else
                "$open${toStringName()}$close"
        }
    }

    internal class EOF : Token(TokenType.EOF) {
        override fun toString(): String = ""
    }

    fun isDoctype(): Boolean = type == TokenType.Doctype

    fun asDoctype(): Doctype = this as Doctype

    fun isStartTag(): Boolean = type == TokenType.StartTag

    fun asStartTag(): StartTag = this as StartTag

    fun isEndTag(): Boolean = type == TokenType.EndTag

    fun asEndTag(): EndTag = this as EndTag

    fun isComment(): Boolean = type == TokenType.Comment

    fun asComment(): Comment = this as Comment

    fun isCharacter(): Boolean = type == TokenType.Character

    fun isCData(): Boolean = this is CData

    fun asCharacter(): Character = this as Character

    fun asXmlDecl(): XmlDecl = this as XmlDecl

    fun isEOF(): Boolean = type == TokenType.EOF

    enum class TokenType {
        Doctype,
        StartTag,
        EndTag,
        Comment,
        ProcessingInstruction,
        Character, // note no CData - treated in builder as an extension of Character
        XmlDecl,
        EOF,
    }
}
