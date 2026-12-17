package it.skrape.internal.parser

import it.skrape.internal.parser.util.StringUtil
import it.skrape.internal.parser.nodes.*
import it.skrape.internal.parser.HtmlTreeBuilderState.Constants.InTableFoster
import it.skrape.internal.parser.HtmlTreeBuilderState.ForeignContent
import it.skrape.internal.parser.Parser.Companion.NAMESPACE_HTML

/**
 * HTML Tree Builder; creates a DOM from Tokens.
 */
internal class HtmlTreeBuilder : TreeBuilder() {
    var state = HtmlTreeBuilderState.Initial
        private set
    private var originalState: HtmlTreeBuilderState? = null
    private var baseUriSetFromDoc = false
    var headElement: Element? = null
    var formElement: FormElement? = null

    // The context guides parsing but is never part of the stack or changed by the parser.
    private var contextElement: Element? = null
    private var fragmentRoot: Element? = null

    internal fun selectContext(): Boolean = contextElement?.elementIs("select", NAMESPACE_HTML) == true

    internal fun adjustedCurrentElement(): Element =
        if (openElements.size == 1) contextElement ?: currentElement() else currentElement()

    internal val formattingElements = ArrayList<Element?>() // null marks a scope boundary
    private val templateModes = ArrayList<HtmlTreeBuilderState>()
    private val pendingTableCharacters = ArrayList<Token.Character>()
    private val emptyEnd = Token.EndTag(this)
    var framesetOk = true
    var isFosterInserts: Boolean = false // if next inserts should be fostered
    var isFragmentParsing: Boolean = false // if parsing a fragment of html
        private set

    override fun defaultSettings(): ParseSettings {
        return ParseSettings.htmlDefault
    }

    override fun initialiseParse(input: String, baseUri: String, parser: Parser) {
        // Normalize literal line breaks before tokenization. A later &#13; must remain CR.
        val html = normalizeLineBreaks(input)
        host = parser.scriptHandler?.takeIf { parser.scriptingEnabled }?.let {
            require(parser.errorLimit == 0) { "Script insertion changes source positions" }
            ScriptHost(it)
        }
        initialiseTree(html, baseUri, parser)
        reader.diagnostics = parser.beginDiagnostics(html)

        // A reused parser must not reconstruct formatting from a previous document or fragment.
        formattingElements.clear()
        hasSelectedContent = false
        copyBudget = html.length
        formattingWork = 65536L + 256L * html.length
        skipInitialLf = false
        state = HtmlTreeBuilderState.Initial
        originalState = null
        baseUriSetFromDoc = false
        headElement = null
        formElement = null
        contextElement = null
        fragmentRoot = null
        templateModes.clear()
        pendingTableCharacters.clear()
        framesetOk = true
        isFosterInserts = false
        isFragmentParsing = false
    }

    override fun initialiseParseFragment(context: Element?) {
        // context may be null
        state = HtmlTreeBuilderState.Initial
        isFragmentParsing = true

        if (context != null) {
            contextElement = context
            context.ownerDocument()?.let { doc.quirksMode = it.quirksMode }
            if (context.tag.namespace == NAMESPACE_HTML) {
                val name = context.normalName()
                val initial = when (name) {
                    "title", "textarea" -> TokeniserState.Rcdata
                    "style", "xmp", "iframe", "noembed", "noframes" -> TokeniserState.Rawtext
                    "noscript" -> if (parser.scriptingEnabled) TokeniserState.Rawtext else TokeniserState.Data
                    "script" -> TokeniserState.ScriptData
                    "plaintext" -> TokeniserState.PLAINTEXT
                    else -> TokeniserState.Data
                }
                tokeniser.transition(initial)
                if (name == "template") pushTemplateMode(HtmlTreeBuilderState.InTemplate)
            }

            // Only a synthetic html element is in scope. Closing tags cannot pop the context.
            val root = Element(tagFor("html", "html", NAMESPACE_HTML, settings), baseUri)
            fragmentRoot = root
            doc.appendChild(root)
            push(root)
            resetInsertionMode()

            // setup form element to nearest form on context (up ancestor chain). ensures form controls are associated
            // with form correctly
            var formSearch: Element? = context
            while (formSearch != null) {
                if (formSearch is FormElement) {
                    formElement = formSearch
                    break
                }
                formSearch = formSearch.parent()
            }
        }
    }

    override fun completeParseFragment(): List<Node> {
        val root = fragmentRoot ?: doc
        fragmentRoot = null
        contextElement = null
        formElement = null
        return root.childNodes()
    }

    private var host: ScriptHost? = null

    override fun completeParse() {
        host = null
        super.completeParse()
    }

    internal fun runScript(script: Element) {
        val active = host ?: return
        if (isFragmentParsing || templateModes.isNotEmpty() || script.hasAttr("src")) return
        active.run(doc, script, reader)
    }

    private var hasSelectedContent = false
    private var copyBudget = 0
    private var formattingWork = 0L

    override fun pop(): Element {
        val element = super.pop()
        if (hasSelectedContent && element.elementIs("select", NAMESPACE_HTML)) {
            copyBudget = element.populateSelectedContent(doc, copyBudget)
        }
        return element
    }

    private var skipInitialLf = false

    internal fun ignoreNextLineFeed() {
        skipInitialLf = true
    }

    override fun process(token: Token): Boolean {
        if (skipInitialLf) {
            skipInitialLf = false
            if (token is Token.Character && token.getData().startsWith('\n')) {
                token.data(token.getData().substring(1))
                if (token.getData().isEmpty()) return true
            }
        }
        // A text mode must finish its token or flush pending table text before EOF is reprocessed.
        if (token.isEOF() && templateModeSize() > 0 &&
            state != HtmlTreeBuilderState.Text && state != HtmlTreeBuilderState.InTableText
        ) {
            finishTemplates()
        }
        if (token is Token.ProcessingInstruction) {
            val parent = when (state) {
                HtmlTreeBuilderState.AfterBody -> openElements.firstOrNull() ?: doc
                HtmlTreeBuilderState.AfterAfterBody, HtmlTreeBuilderState.AfterAfterFrameset -> doc
                else -> currentElement()
            }
            parent.insertionTarget().appendChild(ProcessingInstruction(token.target, token.data))
            return true
        }
        val dispatch = if (useCurrentOrForeignInsert(token)) this.state else ForeignContent
        return dispatch.process(token, this)
    }

    // HTML tree construction switches back from foreign content at integration points.
    private fun useCurrentOrForeignInsert(token: Token): Boolean {
        if (openElements.isEmpty() || token is Token.EOF) return true
        val current = adjustedCurrentElement()
        val namespace = current.tag.namespace
        return when {
            namespace == NAMESPACE_HTML -> true
            token is Token.Character -> isMathmlTextIntegration(current) || isHtmlIntegration(current)
            token !is Token.StartTag -> false
            isMathmlTextIntegration(current) -> token.normalName != "mglyph" && token.normalName != "malignmark"
            namespace == Parser.NAMESPACE_MATHML &&
                current.nameIs("annotation-xml") && token.normalName == "svg" -> true
            else -> isHtmlIntegration(current)
        }
    }

    fun process(token: Token, state: HtmlTreeBuilderState): Boolean = state.process(token, this)

    fun transition(state: HtmlTreeBuilderState) {
        this.state = state
    }

    fun markInsertionMode() {
        originalState = state
    }

    fun restoreInsertionMode() {
        state = checkNotNull(originalState)
    }

    fun maybeSetBaseUri(base: Element) {
        if (baseUriSetFromDoc || templateModeSize() > 0) {
            // A base element in a detached fragment cannot change the document URL.
            return
        }
        val href: String = base.absUrl("href")
        if (href.isNotEmpty()) { // ignore <base target> etc
            baseUri = href
            baseUriSetFromDoc = true
            doc.setBaseUri(href) // set on the doc so doc.createElement(Tag) will get updated base, and to update all descendants
        }
    }

    fun createElementFor(startTag: Token.StartTag, namespace: String, forcePreserveCase: Boolean): Element {
        val attributes = startTag.attributes
        val name = startTag.name()
        if (namespace != NAMESPACE_HTML) attributes?.foreign = true
        if (namespace == NAMESPACE_HTML && name == "selectedcontent") hasSelectedContent = true
        val tagName = when (namespace) {
            Parser.NAMESPACE_SVG -> {
                attributes?.adjustNames(::svgAttributeName)
                svgTagName(name)
            }
            Parser.NAMESPACE_MATHML -> {
                attributes?.adjustNames { if (it == "definitionurl") "definitionURL" else it }
                name
            }
            else -> name
        }
        val cachedTag = tagFor(
            tagName, startTag.retrieveNormalName(), namespace,
            if (forcePreserveCase) ParseSettings.preserveCase else settings
        )

        // SEEN_SELF_CLOSE is occurrence-specific. A cached SVG/MathML tag may also appear with explicit end tags.
        val tag = if (startTag.selfClosing && namespace != NAMESPACE_HTML) cachedTag.copy() else cachedTag
        return when {
            namespace == NAMESPACE_HTML && name == "template" ->
                TemplateElement(tag, attributes, baseUri).also(doc::registerTemplate)
            tag.normalName == "form" -> FormElement(tag, null, attributes)
            else -> Element(tag, null, attributes)
        }
    }

    /** Inserts an HTML element for the given tag)  */
    fun insertElementFor(startTag: Token.StartTag): Element {
        val el: Element = createElementFor(startTag, NAMESPACE_HTML, false)
        doInsertElement(el)

        if (el.tag.isEmpty()) {
            if (startTag.selfClosing) reader.diagnostics?.acknowledgeSolidus()
            pop()
        } else if (startTag.selfClosing && el.tag.isKnownTag() && el.tag.isSelfClosing()) {
            // Close the text mode before emitting the synthetic end tag.
            tokeniser.transition(TokeniserState.Data)
            tokeniser.emit(emptyEnd.reset().name(el.tagName()))
        }
        return el
    }

    /**
     * Inserts a foreign element using the adjusted tag and attribute names.
     */
    fun insertForeignElementFor(startTag: Token.StartTag, namespace: String): Element {
        val el: Element = createElementFor(startTag, namespace, true)
        doInsertElement(el)

        if (startTag.selfClosing) { // foreign els are OK to self-close
            reader.diagnostics?.acknowledgeSolidus()
            el.tag.setSeenSelfClose() // remember this is self-closing for output
            pop()
        }

        return el
    }

    fun insertEmptyElementFor(startTag: Token.StartTag): Element {
        if (startTag.selfClosing) reader.diagnostics?.acknowledgeSolidus()
        val el = createElementFor(startTag, NAMESPACE_HTML, false)
        doInsertElement(el)
        pop()
        return el
    }

    fun insertFormElement(startTag: Token.StartTag, onStack: Boolean): FormElement {
        val el = createElementFor(startTag, NAMESPACE_HTML, false) as FormElement

        if (templateModeSize() == 0) formElement = el

        doInsertElement(el)
        if (!onStack) pop()
        return el
    }

    /** Inserts the Element onto the stack. All element inserts must run through this method. Performs any general
     *  tests on the Element before insertion.
     * @param el the Element to insert and make the current element
     */
    private fun doInsertElement(el: Element) {
        insertNode(el, currentElement())
        push(el)
    }

    fun insertCommentNode(token: Token.Comment) {
        val node = Comment(token.getData())
        val target = when (state) {
            HtmlTreeBuilderState.AfterBody -> openElements.firstOrNull() ?: doc
            HtmlTreeBuilderState.AfterAfterBody, HtmlTreeBuilderState.AfterAfterFrameset -> doc
            else -> currentElement()
        }
        target.insertionTarget().appendChild(node)
    }

    /** Inserts the provided character token into the current element. Any nulls in the data will be removed.  */
    fun insertCharacterNode(token: Token.Character, replace: Boolean = false) {
        token.normalizeNulls(replace)
        insertCharacterToElement(token, currentElement())
    }

    fun insertCharacterToElement(token: Token.Character, element: Element) {
        val data = token.getData()
        val node = when {
            token is Token.CData -> CDataNode(data)
            element.tag.has(Tag.DATA) -> DataNode(data)
            else -> TextNode(data)
        }
        insertNode(node, element)
    }

    fun onStack(el: Element): Boolean {
        return onStack(openElements, el)
    }

    /** Checks if there is an HTML element with the given name on the stack.  */
    fun onStack(elName: String?): Boolean {
        return getFromStack(elName) != null
    }

    /** Gets the nearest (lowest) HTML element with the given name from the stack.  */

    fun getFromStack(name: String?): Element? =
        openElements.lastOrNull { it.elementIs(name, NAMESPACE_HTML) }

    fun removeFromStack(el: Element): Boolean {
        val index = openElements.indexOfLast { it === el }
        if (index < 0) return false
        openElements.removeAt(index)
        return true
    }

    private inline fun popThrough(matches: (Element) -> Boolean): Element? {
        while (openElements.isNotEmpty()) {
            val element = pop()
            if (matches(element)) return element
        }
        return null
    }

    fun popStackToClose(name: String): Element? = popThrough { it.elementIs(name, NAMESPACE_HTML) }

    fun popStackToCloseAnyNamespace(name: String): Element? = popThrough { it.nameIs(name) }

    fun popStackToClose(vararg names: String) {
        popThrough { it.tag.namespace == NAMESPACE_HTML && it.normalName() in names }
    }

    fun clearStackToTableContext() {
        clearStackToContext("table", "template")
    }

    fun clearStackToTableBodyContext() {
        clearStackToContext("tbody", "tfoot", "thead", "template")
    }

    fun clearStackToTableRowContext() {
        clearStackToContext("tr", "template")
    }

    /** Removes elements from the stack until one of the supplied HTML elements is removed.  */
    private fun clearStackToContext(vararg nodeNames: String) {
        while (openElements.isNotEmpty()) {
            val next = openElements.last()
            if (next.tag.namespace == NAMESPACE_HTML &&
                (next.nameIs("html") || next.normalName() in nodeNames)
            ) return
            pop()
        }
    }

    fun insertOnStackAfter(after: Element, inEl: Element) {
        val index = openElements.lastIndexOf(after)
        // The reference element can disappear during adoption on malformed input.
        if (index < 0) openElements.add(inEl) else openElements.add(index + 1, inEl)
    }

    /**
     * Reset the insertion mode by searching the full stack of open elements.
     * @return true if the insertion mode was actually changed.
     */
    fun resetInsertionMode(): Boolean {
        val previous = state
        state = insertionMode()
        return state != previous
    }

    private fun insertionMode(): HtmlTreeBuilderState {
        for (index in openElements.indices.reversed()) {
            val last = index == 0
            val node = if (last) contextElement ?: openElements[index] else openElements[index]
            if (node.tag.namespace != NAMESPACE_HTML) continue
            insertionModeFor(node.normalName(), last)?.let { return it }
        }
        return HtmlTreeBuilderState.InBody
    }

    private fun insertionModeFor(name: String, last: Boolean): HtmlTreeBuilderState? = when (name) {
        "td", "th" -> if (last) null else HtmlTreeBuilderState.InCell
        "head" -> if (last) null else HtmlTreeBuilderState.InHead
        "template" -> checkNotNull(currentTemplateMode()) { "Missing template insertion mode" }
        "html" -> if (headElement == null) HtmlTreeBuilderState.BeforeHead else HtmlTreeBuilderState.AfterHead
        "body" -> HtmlTreeBuilderState.InBody
        "frameset" -> HtmlTreeBuilderState.InFrameset
        else -> tableInsertionMode(name)
    }

    private fun tableInsertionMode(name: String): HtmlTreeBuilderState? = when (name) {
        "tr" -> HtmlTreeBuilderState.InRow
        "tbody", "thead", "tfoot" -> HtmlTreeBuilderState.InTableBody
        "caption" -> HtmlTreeBuilderState.InCaption
        "colgroup" -> HtmlTreeBuilderState.InColumnGroup
        "table" -> HtmlTreeBuilderState.InTable
        else -> null
    }

    /** Places the body back onto the stack and moves to InBody, for cases in AfterBody / AfterAfterBody when more content comes  */
    fun resetBody() {
        if (!onStack("body")) {
            openElements.add(doc.body()) // not onNodeInserted, as already seen
        }
        transition(HtmlTreeBuilderState.InBody)
    }

    // https://html.spec.whatwg.org/multipage/parsing.html#has-an-element-in-the-specific-scope
    private inline fun inSpecificScope(boundaries: Set<String>, isTarget: (String) -> Boolean): Boolean {
        val stack = openElements
        for (index in stack.indices.reversed()) {
            val element = stack[index]
            val name = element.normalName()
            when (element.tag.namespace) {
                NAMESPACE_HTML -> {
                    if (isTarget(name)) return true
                    if (name in boundaries) return false
                }
                Parser.NAMESPACE_MATHML ->
                    if (boundaries !== TagSearchTableScope && name in TagSearchInScopeMath) return false
                Parser.NAMESPACE_SVG ->
                    if (boundaries !== TagSearchTableScope && name in TagSearchInScopeSvg) return false
            }
        }
        return false
    }

    fun inScope(targetNames: Array<String>): Boolean =
        inSpecificScope(TagsSearchInScope) { it in targetNames }

    fun inScope(targetName: String): Boolean = inSpecificScope(TagsSearchInScope) { it == targetName }

    fun inListItemScope(targetName: String): Boolean = inSpecificScope(TagSearchList) { it == targetName }

    fun inButtonScope(targetName: String): Boolean = inSpecificScope(TagSearchButton) { it == targetName }

    fun inTableScope(targetName: String): Boolean = inSpecificScope(TagSearchTableScope) { it == targetName }

    fun resetPendingTableCharacters() {
        pendingTableCharacters.clear()
    }

    val tableCharacters: List<Token.Character> get() = pendingTableCharacters

    fun addPendingTableCharacters(c: Token.Character) {
        // make a copy of the token to maintain its state (as Tokens are otherwise reset)
        val copy: Token.Character = Token.Character(c)
        pendingTableCharacters.add(copy)
    }

    fun generateImpliedEndTags(excludeTag: String?) {
        while (true) {
            val current = currentElement()
            if (current.normalName() !in TagSearchEndTags || current.elementIs(excludeTag, NAMESPACE_HTML)) return
            pop()
        }
    }

    fun generateImpliedEndTags(thorough: Boolean = false) {
        val implied = if (thorough) TagThoroughSearchEndTags else TagSearchEndTags
        while (currentElement().tag.namespace == NAMESPACE_HTML && currentElement().normalName() in implied) pop()
    }

    fun closeElement(name: String) {
        generateImpliedEndTags(name)

        popStackToClose(name)
    }

    fun removeLastFormattingElement(): Element? = formattingElements.removeLastOrNull()

    // active formatting elements
    fun pushActiveFormattingElements(`in`: Element) {
        host?.remember(`in`)
        checkActiveFormattingElements(`in`)
        formattingElements.add(`in`)
    }

    fun checkActiveFormattingElements(`in`: Element) {
        var numSeen = 0
        val size: Int = formattingElements.size - 1
        for (pos in size downTo 0) {
            val el: Element = formattingElements[pos] ?: break // marker
            // Bound pathological lists of distinct formatting tags without silently ignoring older entries.
            require(--formattingWork >= 0) { "Active formatting exceeded the document work budget" }
            if (isSameFormattingElement(`in`, el)) numSeen++
            if (numSeen == 3) {
                formattingElements.removeAt(pos)
                break
            }
        }
    }

    private fun originalAttributes(element: Element): Attributes? =
        host?.attributes?.get(element) ?: element.attributes

    private fun isSameFormattingElement(a: Element, b: Element): Boolean =
        a.normalName() == b.normalName() && a.tag.namespace == b.tag.namespace &&
            if (host == null) a.attributes() == b.attributes() else originalAttributes(a) == originalAttributes(b)

    // Adoption and reconstruction both recreate the original start tag, including all its attributes.
    internal fun copyFormattingElement(entry: Element): Element {
        val attributes = originalAttributes(entry)
        copyBudget -= 1 + (attributes?.size() ?: 0)
        require(copyBudget >= 0) { "Formatting exceeded the document copy budget" }
        return Element(entry.tag, null, attributes?.clone()).also { host?.remember(it) }
    }

    fun reconstructFormattingElements() {
        var pos = formattingElements.lastIndex
        val last = formattingElements.lastOrNull() ?: return
        if (onStack(last)) return
        while (pos > 0) {
            val prior = formattingElements[pos - 1] ?: break
            if (onStack(prior)) break
            pos--
        }
        for (index in pos..formattingElements.lastIndex) {
            val entry = checkNotNull(formattingElements[index])
            val replacement = copyFormattingElement(entry)
            doInsertElement(replacement)
            formattingElements[index] = replacement
        }
    }

    fun clearFormattingElementsToLastMarker() {
        while (!formattingElements.isEmpty()) {
            removeLastFormattingElement() ?: break
        }
    }

    fun removeFromActiveFormattingElements(el: Element) {
        for (pos in formattingElements.indices.reversed()) {
            val next: Element? = formattingElements[pos]
            if (next === el) {
                formattingElements.removeAt(pos)
                break
            }
        }
    }

    fun isInActiveFormattingElements(el: Element): Boolean {
        return onStack(formattingElements, el)
    }

    fun getActiveFormattingElement(nodeName: String?): Element? {
        for (pos in formattingElements.indices.reversed()) {
            val next: Element? = formattingElements[pos]
            if (next == null) {
                // scope marker
                break
            } else if (next.nameIs(nodeName)) {
                return next
            }
        }
        return null
    }

    fun insertMarkerToFormattingElements() {
        formattingElements.add(null)
    }

    internal fun processWithFosterParenting(token: Token) {
        val previous = isFosterInserts
        isFosterInserts = true
        try {
            process(token, HtmlTreeBuilderState.InBody)
        } finally {
            isFosterInserts = previous
        }
    }

    internal fun insertNode(node: Node, target: Element) {
        if (isFosterInserts && target.tag.namespace == NAMESPACE_HTML &&
            StringUtil.inSorted(target.normalName(), InTableFoster)
        ) {
            insertInFosterParent(node)
        } else {
            target.insertionTarget().appendChild(node)
        }
    }

    // https://html.spec.whatwg.org/multipage/parsing.html#appropriate-place-for-inserting-a-node
    fun insertInFosterParent(inNode: Node) {
        val stack = openElements
        for (i in stack.indices.reversed()) {
            val ancestor = stack[i]
            if (ancestor.elementIs("template", NAMESPACE_HTML)) {
                ancestor.insertionTarget().appendChild(inNode)
                return
            }
            if (ancestor.elementIs("table", NAMESPACE_HTML)) {
                // A host can move the table directly under Document. It cannot have a sibling element or text.
                if (ancestor.parent() is Document) return
                if (ancestor.parent() != null) {
                    ancestor.before(inNode)
                } else {
                    stack[(i - 1).coerceAtLeast(0)].insertionTarget().appendChild(inNode)
                }
                return
            }
        }
        stack.first().appendChild(inNode)
    }

    private fun finishTemplates() {
        // Iterative EOF recovery. A fragment's synthetic context is not an open template.
        val stack = openElements
        val outermost = stack.indexOfFirst { it is TemplateElement }
        if (outermost < 0) return
        while (stack.size > outermost) {
            if (pop() is TemplateElement) {
                clearFormattingElementsToLastMarker()
                popTemplateMode()
            }
        }
        resetInsertionMode()
    }

    fun pushTemplateMode(state: HtmlTreeBuilderState) {
        templateModes.add(state)
    }

    fun popTemplateMode(): HtmlTreeBuilderState? = templateModes.removeLastOrNull()

    fun templateModeSize(): Int = templateModes.size

    fun currentTemplateMode(): HtmlTreeBuilderState? = templateModes.lastOrNull()

    companion object {
        private val TagsSearchInScope = setOf( // a particular element in scope
            "applet", "caption", "html", "marquee", "object", "select", "table", "td", "template", "th"
        )

        // math and svg namespaces for particular element in scope
        val TagSearchInScopeMath: Array<String> = arrayOf(
            "annotation-xml", "mi", "mn", "mo", "ms", "mtext"
        )
        val TagSearchInScopeSvg: Array<String> = arrayOf(
            "desc", "foreignobject", "title" // note normalized to lowercase to match other scope searches; will preserve input case as appropriate
        )
        private val TagSearchList = TagsSearchInScope + setOf("ol", "ul")
        private val TagSearchButton = TagsSearchInScope + "button"
        private val TagSearchTableScope = setOf("html", "table", "template")
        private val TagSearchEndTags =
            setOf("dd", "dt", "li", "optgroup", "option", "p", "rb", "rp", "rt", "rtc")
        private val TagThoroughSearchEndTags = setOf(
            "caption", "colgroup", "dd", "dt", "li", "optgroup", "option", "p", "rb",
            "rp", "rt", "rtc", "tbody", "td", "tfoot", "th", "thead", "tr",
        )
        private val TagSearchSpecial = setOf(
            "address", "applet", "area", "article", "aside", "base", "basefont", "bgsound", "blockquote", "body", "br",
            "button", "caption", "center", "col", "colgroup", "dd", "details", "dir", "div", "dl", "dt", "embed",
            "fieldset", "figcaption", "figure", "footer", "form", "frame", "frameset", "h1", "h2", "h3", "h4", "h5", "h6",
            "head", "header", "hgroup", "hr", "html", "iframe", "img", "input", "li", "link", "listing", "main",
            "marquee", "menu", "meta", "nav", "noembed", "noframes", "noscript", "object", "ol", "p", "param", "plaintext",
            "pre", "script", "search", "section", "select", "source", "style", "summary", "table", "tbody", "td",
            "template", "textarea", "tfoot", "th", "thead", "title", "tr", "track", "ul", "wbr", "xmp"
        )
        // The special list also includes annotation-xml.
        val TagSearchSpecialMath: Array<String> =
            arrayOf("annotation-xml", "mi", "mn", "mo", "ms", "mtext")
        val TagMathMlTextIntegration: Array<String> = arrayOf("mi", "mn", "mo", "ms", "mtext")
        val TagSvgHtmlIntegration: Array<String> = arrayOf("desc", "foreignObject", "title")

        private fun onStack(queue: List<Element?>, element: Element): Boolean {
            for (pos in queue.indices.reversed()) {
                if (queue[pos] === element) return true
            }
            return false
        }

        fun isMathmlTextIntegration(el: Element): Boolean {
            /*
            A node is a MathML text integration point if it is one of the following elements:
            A MathML mi element
            A MathML mo element
            A MathML mn element
            A MathML ms element
            A MathML mtext element
             */
            return (
                    Parser.NAMESPACE_MATHML == el.tag.namespace &&
                            StringUtil.inSorted(el.normalName(), TagMathMlTextIntegration)
                    )
        }

        fun isHtmlIntegration(el: Element): Boolean {
            /*
            A node is an HTML integration point if it is one of the following elements:
            A MathML annotation-xml element whose start tag token had an attribute with the name "encoding" whose value was an ASCII case-insensitive match for the string "text/html"
            A MathML annotation-xml element whose start tag token had an attribute with the name "encoding" whose value was an ASCII case-insensitive match for the string "application/xhtml+xml"
            An SVG foreignObject element
            An SVG desc element
            An SVG title element
             */
            if (Parser.NAMESPACE_MATHML == el.tag.namespace && el.nameIs("annotation-xml")) {
                val encoding: String = el.attr("encoding").asciiLowercase()
                if (encoding == "text/html" || encoding == "application/xhtml+xml") return true
            }

            // note using .tagName for case-sensitive hit here of foreignObject
            return Parser.NAMESPACE_SVG == el.tag.namespace && el.tagName() in TagSvgHtmlIntegration
        }

        fun isSpecial(el: Element): Boolean {
            val namespace = el.tag.namespace
            val name = el.normalName()
            return when (namespace) {
                NAMESPACE_HTML -> name in TagSearchSpecial
                Parser.NAMESPACE_MATHML -> StringUtil.inSorted(name, TagSearchSpecialMath)
                Parser.NAMESPACE_SVG -> StringUtil.inSorted(name, TagSvgHtmlIntegration)
                else -> false
            }
        }

    }
}
