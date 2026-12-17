package it.skrape.internal.parser.nodes

import it.skrape.internal.parser.nodes.Document.OutputSettings.Syntax
import it.skrape.internal.parser.util.StringUtil

/**
 * A `<!DOCTYPE>` node.
 * Create a new doctype element.
 * @param name the doctype's name
 * @param publicId the doctype's public ID
 * @param systemId the doctype's system ID
 */
internal class DocumentType(name: String, publicId: String?, systemId: String?) : LeafNode(name) {
    private val publicId = publicId
    private val systemId = systemId
    private var keyword = when {
        publicId != null -> PUBLIC_KEY
        systemId != null -> SYSTEM_KEY
        else -> ""
    }

    fun setPubSysKey(value: String?) {
        if (value != null) keyword = value
    }

    fun name(): String = coreValue()
    fun publicId(): String = publicId.orEmpty()
    fun systemId(): String = systemId.orEmpty()

    override fun nodeName(): String {
        return "#doctype"
    }

    override fun outerHtmlHead(accum: Appendable, out: Document.OutputSettings) {
        val simple = out.syntax == Syntax.HTML && publicId == null && systemId == null
        accum.append(if (simple) "<!doctype" else "<!DOCTYPE")
        if (!StringUtil.isBlank(name())) accum.append(' ').append(name())
        if (keyword.isNotEmpty()) accum.append(' ').append(keyword)
        // Missing identifiers have no quotes. Explicitly empty ones keep their quotes.
        publicId?.let { accum.append(" \"").append(it).append('"') }
        systemId?.let { accum.append(" \"").append(it).append('"') }
        accum.append('>')
    }

    companion object {
        const val PUBLIC_KEY: String = "PUBLIC"
        const val SYSTEM_KEY: String = "SYSTEM"
    }
}
