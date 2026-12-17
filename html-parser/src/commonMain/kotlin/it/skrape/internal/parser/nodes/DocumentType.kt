package it.skrape.internal.parser.nodes

import it.skrape.internal.parser.util.QuietAppendable
import it.skrape.internal.parser.util.StringUtil
import it.skrape.internal.parser.nodes.Document.OutputSettings.Syntax

/**
 * A `<!DOCTYPE>` node.
 * Create a new doctype element.
 * @param name the doctype's name
 * @param publicId the doctype's public ID
 * @param systemId the doctype's system ID
 */
internal class DocumentType(name: String, publicId: String?, systemId: String?) : LeafNode(name) {
    init {
        attributes().add(NAME_KEY, name)
        // Missing identifiers have no attribute. An explicitly empty one still needs its quotes.
        if (publicId != null) attributes().add(PUBLIC_ID, publicId)
        if (systemId != null) attributes().add(SYSTEM_ID, systemId)
        updatePubSyskey()
    }

    fun setPubSysKey(value: String?) {
        if (value != null) attr(PUB_SYS_KEY, value)
    }

    private fun updatePubSyskey() {
        if (hasAttr(PUBLIC_ID)) {
            attributes().add(PUB_SYS_KEY, PUBLIC_KEY)
        } else if (hasAttr(SYSTEM_ID)) {
            attributes().add(PUB_SYS_KEY, SYSTEM_KEY)
        }
    }

    /**
     * Get this doctype's name (when set, or empty string)
     * @return doctype name
     */
    fun name(): String {
        return attr(NAME_KEY)
    }

    /**
     * Get this doctype's Public ID (when set, or empty string)
     * @return doctype Public ID
     */
    fun publicId(): String {
        return attr(PUBLIC_ID)
    }

    /**
     * Get this doctype's System ID (when set, or empty string)
     * @return doctype System ID
     */
    fun systemId(): String {
        return attr(SYSTEM_ID)
    }

    override fun nodeName(): String {
        return "#doctype"
    }

    override fun outerHtmlHead(accum: QuietAppendable, out: Document.OutputSettings) {
        if (out.syntax() == Syntax.HTML && !hasAttr(PUBLIC_ID) && !hasAttr(SYSTEM_ID)) {
            // looks like a html5 doctype, go lowercase for aesthetics
            accum.append("<!doctype")
        } else {
            accum.append("<!DOCTYPE")
        }
        if (has(NAME_KEY))
            accum.append(" ").append(attr(NAME_KEY))
        if (has(PUB_SYS_KEY))
            accum.append(" ").append(attr(PUB_SYS_KEY))
        if (hasAttr(PUBLIC_ID))
            accum.append(" \"").append(attr(PUBLIC_ID)).append('"')
        if (hasAttr(SYSTEM_ID))
            accum.append(" \"").append(attr(SYSTEM_ID)).append('"')
        accum.append('>')
    }

    private fun has(attribute: String): Boolean {
        return !StringUtil.isBlank(attr(attribute))
    }

    companion object {
        // todo needs a bit of a chunky cleanup. this level of detail isn't needed
        const val PUBLIC_KEY: String = "PUBLIC"
        const val SYSTEM_KEY: String = "SYSTEM"
        private const val NAME_KEY: String = "name"
        private const val PUB_SYS_KEY: String = "pubSysKey" // PUBLIC or SYSTEM
        private const val PUBLIC_ID: String = "publicId"
        private const val SYSTEM_ID: String = "systemId"
    }
}
