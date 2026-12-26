package it.skrape.internal.parser

import it.skrape.internal.parser.Parser.Companion.NAMESPACE_XML
import it.skrape.internal.parser.nodes.*

/** Build an XML tree without HTML recovery or implied elements. */
internal class XmlTreeBuilder : TreeBuilder() {
    // Store only changed bindings. A document with nested namespaces need not copy each ancestor's map.
    private data class Binding(val depth: Int, val prefix: String, val previous: String?)

    private val namespaces = mutableMapOf<String, String>()
    private val bindings = ArrayDeque<Binding>()

    override val defaultSettings: ParseSettings = ParseSettings.preserveCase
    override val defaultNamespace: String = NAMESPACE_XML
    override val defaultTagSet: TagSet get() = TagSet()

    override fun initialiseParse(input: String, baseUri: String, parser: Parser) {
        super.initialiseParse(input, baseUri, parser)
        bindings.clear()
        namespaces.clear()
        namespaces["xml"] = NAMESPACE_XML
        namespaces[""] = NAMESPACE_XML
    }

    override fun initialiseParseFragment(context: Element?) {
        if (context == null) return
        context.tag.textState()?.let { tokeniser.transition(it) }
        for (ancestor in context.parents().asReversed()) inherit(ancestor.attributes, depth = -1)
        inherit(context.attributes, depth = -1)
    }

    override fun completeParseFragment(): List<Node> = doc.childNodes()

    override fun process(token: Token): Boolean {
        currentToken = token
        when (token) {
            is Token.StartTag -> insertElement(token)
            is Token.EndTag -> popStackToClose(token)
            is Token.Comment -> currentElement().appendChild(Comment(token.getData()))
            is Token.Character -> currentElement().appendChild(characterNode(token))
            is Token.Doctype ->
                currentElement().appendChild(token.toDocumentType(settings.normalizeTag(token.getName())))
            is Token.XmlDecl -> {
                // With no whitespace in <?target?> the tag scanner also consumes the closing '?'.
                val target = if (token.isDeclaration) token.name else token.name.removeSuffix("?")
                val node = XmlDeclaration(target, token.isDeclaration)
                token.attributes?.let { node.attributes.addAll(it) }
                currentElement().appendChild(node)
            }
            is Token.ProcessingInstruction -> error("HTML processing instruction in XML")
            is Token.EOF -> Unit
        }
        return true
    }

    private fun characterNode(token: Token.Character): LeafNode = when {
        token is Token.CData -> CDataNode(token.getData())
        currentElement().tag.has(Tag.DATA) -> DataNode(token.getData())
        else -> TextNode(token.getData())
    }

    private fun inherit(attributes: Attributes?, depth: Int = openElements.size) {
        if (attributes == null) return
        for (attribute in attributes) {
            val prefix = when {
                attribute.key == "xmlns" -> ""
                attribute.key.startsWith("xmlns:") -> attribute.key.substringAfter(':')
                else -> continue
            }
            val previous = namespaces.put(prefix, attribute.value)
            if (depth >= 0) bindings.addLast(Binding(depth, prefix, previous))
        }
    }

    private fun insertElement(token: Token.StartTag) {
        inherit(token.attributes)
        val name = token.name
        val namespace = namespaces[name.substringBefore(':', "")] ?: namespaces.getValue("")
        // XML element types retain their spelling, including for :nth-of-type comparisons.
        val tag = tagFor(name, name, namespace, settings)
        val element = Element(tag, null, token.attributes)
        currentElement().appendChild(element)
        push(element)
        when {
            token.selfClosing -> {
                tag.setSeenSelfClose()
                pop()
            }
            tag.isEmpty() -> pop()
            else -> tag.textState()?.let { tokeniser.transition(it) }
        }
    }

    override fun pop(): Element {
        val element = super.pop()
        while (bindings.lastOrNull()?.depth == openElements.size) {
            val [_, prefix, previous] = bindings.removeLast()
            if (previous == null) namespaces.remove(prefix) else namespaces[prefix] = previous
        }
        return element
    }

    private fun popStackToClose(endTag: Token.EndTag) {
        val name = settings.normalizeTag(endTag.name)
        val top = openElements.lastIndex
        val limit = (top - MAX_QUEUE_DEPTH).coerceAtLeast(0)
        val match = (top downTo limit).firstOrNull { openElements[it].nodeName() == name } ?: return
        while (openElements.size > match) pop()
    }

    private companion object {
        const val MAX_QUEUE_DEPTH = 256
    }
}
