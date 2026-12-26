package it.skrape.internal.parser.nodes

import it.skrape.internal.parser.ParseSettings
import it.skrape.internal.parser.Parser
import it.skrape.internal.parser.Tag

/**
 * A TagSet controls the [Tag] configuration for a Document's parse, and its serialization. It contains the initial
 * defaults, and after the parse, any additionally discovered tags.
 *
 */
internal class TagSet(private val source: TagSet? = null) {
    private val html = HashMap<String, Tag>()
    private val other = mutableMapOf<String, MutableMap<String, Tag>>()

    private fun store(tag: Tag) {
        val tags = if (tag.namespace == Parser.NAMESPACE_HTML) html
        else other.getOrPut(tag.namespace) { mutableMapOf() }
        tags[tag.tagName] = tag
    }

    private fun get(tagName: String, namespace: String): Tag? {
        val tags = if (namespace == Parser.NAMESPACE_HTML) html else other[namespace]
        // A document can modify its own copy without touching the shared tag definitions.
        return tags?.get(tagName) ?: source?.get(tagName, namespace)?.copy()?.also(::store)
    }

    // XML names stay exact, including when a subtree is detached from its document.
    fun xmlTag(name: String, namespace: String): Tag = get(name, namespace)
        ?: Tag(name, name, namespace, parseSettings = ParseSettings.preserveCase).also(::store)

    fun valueOf(tagName: String, normalNameParam: String?, namespace: String, preserveTagCase: Boolean): Tag {
        // Tokenized names have already been split on ASCII whitespace. NBSP is significant.
        val name = if (normalNameParam == null) tagName.trim() else tagName
        require(name.isNotEmpty()) { "Empty tag name" }
        get(name, namespace)?.let { return it }

        val normalized = normalNameParam ?: ParseSettings.normalName(name)
        val spelling = if (preserveTagCase) name else normalized
        val known = get(normalized, namespace)
        return when {
            known == null -> Tag(spelling, normalized, namespace).also(::store)
            spelling == normalized -> known
            else -> known.copy(tagName = spelling).also(::store)
        }
    }

    fun valueOf(tagName: String, namespace: String, settings: ParseSettings = ParseSettings.preserveCase): Tag =
        valueOf(tagName, null, namespace, settings.preserveTagCase)

    private fun setupTags(namespace: String, tagNames: Array<String>, option: Int): TagSet = apply {
        for (name in tagNames) {
            val tag = get(name, namespace) ?: Tag(name, name, namespace).also(::store)
            tag.set(option)
        }
    }

    companion object {
        private val defaults by lazy { initHtmlDefault() }

        fun html(): TagSet = TagSet(defaults)

        private fun initHtmlDefault(): TagSet {
            val blockTags = arrayOf(
                "html", "head", "body", "frameset", "script", "noscript", "style", "meta", "link", "title", "frame",
                "noframes", "section", "nav", "aside", "hgroup", "header", "footer", "p", "h1", "h2", "h3", "h4", "h5",
                "h6", "button",
                "ul", "ol", "pre", "div", "blockquote", "hr", "address", "figure", "figcaption", "form", "fieldset",
                "ins",
                "del", "dl", "dt", "dd", "li", "table", "caption", "thead", "tfoot", "tbody", "colgroup", "col",
                "tr", "th",
                "td", "video", "audio", "canvas", "details", "menu", "plaintext", "template", "article", "main",
                "dialog", "search",
                "center",
                "dir", "applet", "marquee", "listing",  // deprecated but still known / special handling
                "#root" // the outer Document
            )
            val inlineTags = arrayOf(
                "object", "base", "font", "tt", "i", "b", "u", "big", "small", "em", "strong", "dfn", "code",
                "samp", "kbd",
                "var", "cite", "abbr", "time", "acronym", "mark", "ruby", "rt", "rp", "rtc", "a", "img", "wbr", "map",
                "q",
                "sub", "sup", "bdo", "iframe", "embed", "span", "input", "select", "textarea", "label", "optgroup",
                "option", "legend", "datalist", "keygen", "output", "progress", "meter", "area", "param", "source",
                "track",
                "summary", "command", "device", "basefont", "bgsound", "menuitem",
                "data", "bdi", "s", "strike", "nobr",
                "rb",  // deprecated but still known / special handling
            )
            val inlineContainers = arrayOf( // can only contain inline; aka phrasing content
                "title", "a", "p", "h1", "h2", "h3", "h4", "h5", "h6", "pre", "address", "li", "th", "td", "script",
                "style",
                "ins", "del", "s", "button"
            )
            val voidTags = arrayOf(
                "meta", "link", "base", "frame", "img", "br", "wbr", "embed", "hr", "input", "keygen", "col",
                "device", "area", "basefont", "bgsound", "param", "source", "track"
            )
            val preserveWhitespaceTags = arrayOf(
                "pre", "plaintext", "title", "textarea", "script"
            )
            val rcdataTags = arrayOf("title", "textarea")
            val dataTags = arrayOf("iframe", "noembed", "noframes", "script", "style", "xmp")

            val blockMathTags = arrayOf("math")
            val inlineMathTags = arrayOf("mi", "mo", "msup", "mn", "mtext")
            val blockSvgTags = arrayOf("svg", "femerge", "femergenode")
            val inlineSvgTags = arrayOf("text")
            val dataSvgTags = arrayOf("script")

            return TagSet()
                .setupTags(Parser.NAMESPACE_HTML, blockTags, Tag.BLOCK)
                .setupTags(Parser.NAMESPACE_HTML, inlineTags, 0)
                .setupTags(Parser.NAMESPACE_HTML, inlineContainers, Tag.INLINE_CONTAINER)
                .setupTags(Parser.NAMESPACE_HTML, voidTags, Tag.VOID)
                .setupTags(Parser.NAMESPACE_HTML, preserveWhitespaceTags, Tag.PRESERVE_WHITESPACE)
                .setupTags(Parser.NAMESPACE_HTML, rcdataTags, Tag.RC_DATA)
                .setupTags(Parser.NAMESPACE_HTML, dataTags, Tag.DATA)

                .setupTags(Parser.NAMESPACE_MATHML, blockMathTags, Tag.BLOCK)
                .setupTags(Parser.NAMESPACE_MATHML, inlineMathTags, 0)
                .setupTags(Parser.NAMESPACE_SVG, blockSvgTags, Tag.BLOCK)
                .setupTags(Parser.NAMESPACE_SVG, inlineSvgTags, 0)
                .setupTags(Parser.NAMESPACE_SVG, dataSvgTags, Tag.DATA)
        }
    }
}
