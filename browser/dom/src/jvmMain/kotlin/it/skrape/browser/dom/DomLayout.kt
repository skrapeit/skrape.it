package it.skrape.browser.dom

import it.skrape.browser.BrowserFailure
import it.skrape.browser.protocol.WorkerWire

/**
 * One document and its first 1024 body elements in tree order, including the body.
 * Indices belong to this frame only. [truncated] means more elements followed.
 */
@ExperimentalDomBrowserApi
public class DomLayout internal constructor(
    public val document: RenderedDocument,
    public val boxes: List<DomBox>,
    public val truncated: Boolean,
)

/**
 * An approximate border box in document CSS pixels. [parent] indexes the enclosing element
 * in [DomLayout.boxes], or is -1 for the root. Inline content can have zero dimensions.
 * [hidden] reports missing layout or hidden visibility, without accounting for occlusion.
 */
@ExperimentalDomBrowserApi
public class DomBox internal constructor(
    public val parent: Int,
    public val tag: String,
    public val hidden: Boolean,
    bounds: BoxBounds,
) {
    public val left: Double = bounds.left
    public val top: Double = bounds.top
    public val width: Double = bounds.width
    public val height: Double = bounds.height
}

internal class BoxBounds(val left: Double, val top: Double, val width: Double, val height: Double)

@OptIn(ExperimentalDomBrowserApi::class)
internal class LayoutCapture(
    override val inert: Boolean = false,
    override val preview: Boolean = false,
    private val readResult: Boolean = false,
) : WorkerCapture {
    private var reader: PreviewReader? = null
    private var result: String? = null

    override fun details(styles: String, data: String) {
        reader = PreviewReader(styles)
        result = data.takeIf { readResult && layout.document.navigation == null }
    }

    fun preview(trace: DomTrace? = null): DomPreview {
        val fields = reader ?: throw BrowserFailure("Preview requires an HTML document")
        requireBrowser(layout.document.navigation == null || trace == null, "Preview requires an HTML document")
        return fields.decode(layout, result, trace)
    }

    lateinit var layout: DomLayout
        private set

    override fun accept(document: RenderedDocument, raw: String) {
        val truncated = raw.endsWith('+')
        val boxes = buildList {
            for (line in raw.removeSuffix("+").lineSequence()) {
                if (line.isEmpty()) continue
                requireBrowser(size < WorkerWire.BOXES, "Too many layout boxes")
                add(parseBox(line, size))
            }
        }
        layout = DomLayout(document, boxes, truncated)
    }
}

private const val BOX_FIELDS = 7
private val tagName = Regex("[a-z0-9:_?-]{1,64}")

@OptIn(ExperimentalDomBrowserApi::class)
private fun parseBox(line: String, index: Int): DomBox {
    val fields = line.split(' ', limit = BOX_FIELDS + 1)
    requireBrowser(fields.size == BOX_FIELDS, "Invalid layout record")
    val values = fields.iterator()
    val parent = values.next().toIntOrNull() ?: throw BrowserFailure("Invalid layout parent")
    requireBrowser(parent in -1 until index, "Invalid layout parent")
    val tag = values.next()
    requireBrowser(tagName.matches(tag), "Invalid layout tag")
    val hidden = when (values.next()) {
        "0" -> false
        "1" -> true
        else -> throw BrowserFailure("Invalid visibility")
    }
    fun coordinate() = values.next().toDoubleOrNull()?.takeIf(Double::isFinite)
        ?: throw BrowserFailure("Invalid layout coordinate")
    val bounds = BoxBounds(coordinate(), coordinate(), coordinate(), coordinate())
    requireBrowser(bounds.width >= 0.0 && bounds.height >= 0.0, "Invalid box size")
    return DomBox(parent, tag, hidden, bounds)
}
