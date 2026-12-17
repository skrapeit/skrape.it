package it.skrape.internal.parser.nodes

import it.skrape.internal.parser.helper.Validate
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

    /**
     * Insert a tag into this TagSet. If the tag already exists, it is replaced.
     *
     * Tags explicitly added like this are considered to be known tags (vs those that are dynamically created via
     * .valueOf() if not already in the set.
     *
     * @param tag the tag to add
     * @return this TagSet
     */
    fun add(tag: Tag): TagSet {
        tag.set(Tag.KNOWN)
        doAdd(tag)
        return this
    }

    private fun doAdd(tag: Tag) {
        val tags = if (tag.namespace == Parser.NAMESPACE_HTML) html
        else other.getOrPut(tag.namespace) { mutableMapOf() }
        tags[tag.tagName] = tag
    }

    /**
     * Get an existing Tag from this TagSet by tagName and namespace. The tag name is not normalized, to support mixed
     * instances.
     *
     * @param tagName the case-sensitive tag name
     * @param namespace the namespace
     * @return the tag, or null if not found
     */
    fun get(tagName: String, namespace: String): Tag? {
        val tags = if (namespace == Parser.NAMESPACE_HTML) html else other[namespace]
        // A document can modify its own copy without touching the shared tag definitions.
        return tags?.get(tagName) ?: source?.get(tagName, namespace)?.clone()?.also(::doAdd)
    }

    /**
     * Tag.valueOf with the normalName via the token.normalName, to save redundant lower-casing passes.
     * Provide a null normalName unless we already have one; will be normalized if required from tagName.
     */
    fun valueOf(tagName: String, normalNameParam: String?, namespace: String, preserveTagCase: Boolean): Tag {
        // The HTML tokenizer has already split ASCII whitespace. NBSP is part of the name.
        var tName = if (normalNameParam == null) tagName.trim() else tagName
        Validate.notEmpty(tName)
        var tag = get(tName, namespace)
        if (tag != null) return tag

        // not found by tagName, try by normal
        var normalName = normalNameParam
        if (normalName == null) normalName = ParseSettings.normalName(tagName)
        tName = if (preserveTagCase) tName else normalName
        tag = get(normalName, namespace)
        if (tag != null) {
            if (preserveTagCase && tName != normalName) {
                tag = tag.clone() // copy so that the name update doesn't reset all instances
                tag.tagName = tName
                doAdd(tag)
            }
            return tag
        }

        // not defined: return a new one
        tag = Tag(tName, normalName, namespace)
        doAdd(tag)
        return tag
    }

    /**
     * Get a Tag by name from this TagSet. If not previously defined (unknown), returns a new tag.
     *
     * New tags will be added to this TagSet.
     *
     * @param tagName Name of tag, e.g. "p". **Case-sensitive**.
     * @param namespace the namespace for the tag.
     * @return The tag, either defined or new generic.
     * @see .valueOf
     */
    fun valueOf(tagName: String, namespace: String, settings: ParseSettings = ParseSettings.preserveCase): Tag {
        return valueOf(tagName, null, namespace, settings.preserveTagCase())
    }

    private fun setupTags(namespace: String, tagNames: Array<String>, tagModifier: (Tag) -> Unit): TagSet {
        for (tagName in tagNames) {
            var tag = get(tagName, namespace)
            if (tag == null) {
                tag = Tag(tagName, tagName, namespace) // normal name is already normal here
                tag.options = 0 // clear defaults
                add(tag)
            }
            tagModifier(tag)
        }
        return this
    }

    companion object {
        val HtmlTagSet: TagSet by lazy { initHtmlDefault() }

        /**
         * Returns a mutable copy of the default HTML tag set.
         */
        fun html(): TagSet {
            return TagSet(HtmlTagSet)
        }

        // Default HTML initialization
        /**
         * Initialize the default HTML tag set.
         */
        fun initHtmlDefault(): TagSet {
            val blockTags = arrayOf(
                "html", "head", "body", "frameset", "script", "noscript", "style", "meta", "link", "title", "frame",
                "noframes", "section", "nav", "aside", "hgroup", "header", "footer", "p", "h1", "h2", "h3", "h4", "h5",
                "h6", "button",
                "ul", "ol", "pre", "div", "blockquote", "hr", "address", "figure", "figcaption", "form", "fieldset", "ins",
                "del", "dl", "dt", "dd", "li", "table", "caption", "thead", "tfoot", "tbody", "colgroup", "col", "tr", "th",
                "td", "video", "audio", "canvas", "details", "menu", "plaintext", "template", "article", "main", "dialog", "search",
                "center", "template",
                "dir", "applet", "marquee", "listing",  // deprecated but still known / special handling
                "#root" // the outer Document
            )
            val inlineTags = arrayOf(
                "object", "base", "font", "tt", "i", "b", "u", "big", "small", "em", "strong", "dfn", "code", "samp", "kbd",
                "var", "cite", "abbr", "time", "acronym", "mark", "ruby", "rt", "rp", "rtc", "a", "img", "wbr", "map",
                "q",
                "sub", "sup", "bdo", "iframe", "embed", "span", "input", "select", "textarea", "label", "optgroup",
                "option", "legend", "datalist", "keygen", "output", "progress", "meter", "area", "param", "source", "track",
                "summary", "command", "device", "area", "basefont", "bgsound", "menuitem", "param", "source", "track",
                "data", "bdi", "s", "strike", "nobr",
                "rb",  // deprecated but still known / special handling
            )
            val inlineContainers = arrayOf( // can only contain inline; aka phrasing content
                "title", "a", "p", "h1", "h2", "h3", "h4", "h5", "h6", "pre", "address", "li", "th", "td", "script", "style",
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
            val blockSvgTags = arrayOf("svg", "femerge", "femergenode") // note these are LC versions, but actually preserve case
            val inlineSvgTags = arrayOf("text")
            val dataSvgTags = arrayOf("script")

            return TagSet()
                .setupTags(Parser.NAMESPACE_HTML, blockTags) { it.set(Tag.BLOCK) }
                .setupTags(Parser.NAMESPACE_HTML, inlineTags) { it.set(0) }
                .setupTags(Parser.NAMESPACE_HTML, inlineContainers) { it.set(Tag.INLINE_CONTAINER) }
                .setupTags(Parser.NAMESPACE_HTML, voidTags) { it.set(Tag.VOID) }
                .setupTags(Parser.NAMESPACE_HTML, preserveWhitespaceTags) { it.set(Tag.PRESERVE_WHITESPACE) }
                .setupTags(Parser.NAMESPACE_HTML, rcdataTags) { it.set(Tag.RC_DATA) }
                .setupTags(Parser.NAMESPACE_HTML, dataTags) { it.set(Tag.DATA) }

                .setupTags(Parser.NAMESPACE_MATHML, blockMathTags) { it.set(Tag.BLOCK) }
                .setupTags(Parser.NAMESPACE_MATHML, inlineMathTags) { it.set(0) }
                .setupTags(Parser.NAMESPACE_SVG, blockSvgTags) { it.set(Tag.BLOCK) }
                .setupTags(Parser.NAMESPACE_SVG, inlineSvgTags) { it.set(0) }
                .setupTags(Parser.NAMESPACE_SVG, dataSvgTags) { it.set(Tag.DATA) }
        }
    }
}
