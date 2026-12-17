package it.skrape.internal.parser.nodes

/** Optional character-data conversion for XML 1.0 consumers. Never applied to HTML parsing. */
internal object XmlInfoset {
    /** Apply XML character restrictions only after HTML tokenization, tree construction and selection. */
    fun convert(document: Document) {
        val pending = ArrayDeque<Node>()
        pending.addLast(document)
        while (pending.isNotEmpty()) {
            when (val node = pending.removeLast()) {
                is Element -> {
                    node.attributes?.convertXmlCharacters()
                    val parent = node.serializationTarget()
                    for (i in parent.childNodeSize() - 1 downTo 0) pending.addLast(parent.childNode(i))
                }
                is Comment -> node.coreValue(comment(node.getData()))
                is TextNode, is DataNode -> {
                    node.coreValue(text(node.coreValue()))
                }
            }
        }
    }

    fun text(value: String): String = convert(value, comment = false)

    fun comment(value: String): String = convert(value, comment = true)

    private fun replacement(ch: Char, comment: Boolean, next: Char?): String? = when {
        ch == '\u000C' -> " "
        comment && ch == '-' && (next == null || next == '-') -> "- "
        ch == '\t' || ch == '\n' || ch == '\r' -> null
        ch in ' '..'\uD7FF' || ch in '\uE000'..'\uFFFD' -> null
        else -> "\uFFFD"
    }

    // Copy unchanged spans only when a replacement is necessary.
    private fun convert(value: String, comment: Boolean): String {
        var result: StringBuilder? = null
        var start = 0
        var index = 0
        while (index < value.length) {
            val ch = value[index++]
            if (ch.isHighSurrogate() && value.getOrNull(index)?.isLowSurrogate() == true) {
                index++
                continue
            }
            val replacement = replacement(ch, comment, value.getOrNull(index))
            if (replacement != null) {
                if (result == null) result = StringBuilder(value.length)
                result.append(value, start, index - 1).append(replacement)
                start = index
            }
        }
        return result?.append(value, start, value.length)?.toString() ?: value
    }
}
