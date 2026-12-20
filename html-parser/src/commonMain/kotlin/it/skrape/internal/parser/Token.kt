package it.skrape.internal.parser

import it.skrape.internal.parser.nodes.*

/** Mutable tokens belong to one parse and reset before reuse. */
internal sealed class Token {
    open fun reset(): Token = this

    class Doctype : Token() {
        val name: TokenData = TokenData()
        var pubSysKey: String? = null
        val publicIdentifier: TokenData = TokenData()
        val systemIdentifier: TokenData = TokenData()
        internal var unclosedIdentifier: TokenData? = null
        var forceQuirks: Boolean = false

        override fun reset(): Token {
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

    sealed class Tag(private val treeBuilder: TreeBuilder) : Token() {
        var name = ""
            private set
        var normalName: String = ""
            private set
        var selfClosing: Boolean = false

        var attributes: Attributes? = null

        val attrName = TokenData()
        private val indexedNames = hashSetOf<String>()
        val attrValue = TokenData()
        var hasEmptyAttrValue = false // distinguish boolean attribute from empty string value

        override fun reset(): Tag {
            name = ""
            normalName = ""
            selfClosing = false
            attributes = null
            if (indexedNames.isNotEmpty()) indexedNames.clear()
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
            // Small tags use a compact linear scan. Index wide tags once, after normalizing names.
            if (indexedNames.isEmpty() && attrs.entryCount >= INDEX_THRESHOLD) {
                attrs.deduplicate()
                attrs.mapTo(indexedNames) { it.key }
            }
            val raw = attrName.value()
            val name = if (treeBuilder is HtmlTreeBuilder) raw.asciiLowercase() else raw.trim { it <= ' ' }
            if (name.isNotEmpty() && (indexedNames.isEmpty() || indexedNames.add(name))) {
                val value = when {
                    attrValue.hasData() -> attrValue.value()
                    hasEmptyAttrValue -> ""
                    else -> null
                }
                attrs.add(name, value)
            }
            resetPendingAttr()
        }

        internal fun checkDuplicate(reader: CharacterReader) {
            if (!attrName.hasData()) return
            if (!reader.isEmpty() && !reader.matchesAny(' ', '\t', '\n', '\r', '\u000c', '/', '=', '>')) return
            val key = attrName.value().asciiLowercase()
            val duplicate = if (indexedNames.isEmpty()) attributes?.hasKey(key) == true else key in indexedNames
            if (duplicate) {
                reader.report("duplicate-attribute")
            }
        }

        fun hasAttributeIgnoreCase(key: String): Boolean = attributes?.hasKeyIgnoreCase(key) == true

        fun finaliseTag() {
            if (attrName.hasData()) newAttribute()
            if (treeBuilder is HtmlTreeBuilder) name = normalName
            // HTML names are already ASCII-folded. XML names keep their original spelling.
            if (indexedNames.isEmpty()) attributes?.deduplicate()
        }

        val displayName: String get() = name.ifEmpty { "[unset]" }

        fun rename(name: String): Tag = apply {
            this.name = name
            normalName = ParseSettings.normalName(name)
        }

        // Ordinary tags arrive in a single run. An RCDATA or script end tag may have a prefix.
        fun appendTagName(part: String) {
            val text = part.replace(TokeniserState.NULL_CHAR, Tokeniser.REPLACEMENT_CHAR)
            name = if (name.isEmpty()) text else name + text
            normalName = if (treeBuilder is HtmlTreeBuilder) {
                name.asciiLowercase()
            } else {
                ParseSettings.normalName(name)
            }
        }

        fun appendTagName(char: Char) = appendTagName(char.toString())

        abstract override fun toString(): String

        companion object {
            private const val INDEX_THRESHOLD = 64
        }
    }

    class StartTag(treeBuilder: TreeBuilder) : Tag(treeBuilder) {
        override fun toString(): String {
            val closer = if (selfClosing) "/>" else ">"
            return if (attributes?.isEmpty() == false) {
                "<$displayName $attributes$closer"
            } else {
                "<$displayName$closer"
            }
        }
    }

    class EndTag(treeBuilder: TreeBuilder) : Tag(treeBuilder) {
        override fun toString(): String = "</$displayName>"
    }

    internal class ProcessingInstruction(val target: String, val data: String) : Token()

    class Comment : Token() {
        private val data = TokenData()

        override fun reset(): Token {
            data.reset()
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

    open class Character() : Token() {
        val data: TokenData = TokenData()

        /** Deep copy */
        constructor(source: Character) : this() {
            this.data.set(source.data.value())
        }

        override fun reset(): Token {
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
    class XmlDecl(treeBuilder: TreeBuilder) : Tag(treeBuilder) {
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
                "$open$displayName $attributes$close"
            else
                "$open$displayName$close"
        }
    }

    object EOF : Token() {
        override fun toString(): String = ""
    }
}
