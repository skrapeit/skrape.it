package it.skrape.internal.parser.nodes

/** Text, comments and other leaf values need no attribute map or child storage. */
internal abstract class LeafNode(private var value: String = "") : Node() {
    fun coreValue(): String = value
    fun coreValue(value: String) {
        this.value = value
    }

    override fun nodeValue(): String = value
    override val baseUri: String get() = parentRef?.baseUri.orEmpty()
    override fun outerHtmlTail(accum: Appendable, out: Document.OutputSettings) = Unit
}
