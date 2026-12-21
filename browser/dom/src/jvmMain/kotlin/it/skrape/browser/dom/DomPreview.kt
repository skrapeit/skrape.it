package it.skrape.browser.dom

import it.skrape.browser.BrowserRequest
import it.skrape.browser.protocol.PreviewWire

/**
 * One opt-in frame. Each entry in [styles] corresponds to the box at the same index in [layout].
 * [truncated] also covers omitted style values or text. All data, including [scriptResult], is
 * untrusted page content. A network [trace] may contain sensitive response data.
 */
@ExperimentalDomBrowserApi
public class DomPreview internal constructor(
    public val layout: DomLayout,
    public val styles: List<DomStyle>,
    public val textRuns: List<DomTextRun>,
    public val truncated: Boolean,
    public val scriptResult: String?,
    public val trace: DomTrace?,
)

/** Visible text in tree order, before whitespace processing. [owner] indexes the direct
 * parent in [DomLayout.boxes]. A line break belongs to the br element itself. */
@ExperimentalDomBrowserApi
public class DomTextRun internal constructor(public val owner: Int, public val text: String)

/** A bounded subset of computed CSS values. An unavailable value is the empty string. */
@ExperimentalDomBrowserApi
public class DomStyle internal constructor(private val values: Map<String, String>) {
    public val display: String get() = values.getValue("display")
    public val position: String get() = values.getValue("position")
    public val color: String get() = values.getValue("color")
    public val backgroundColor: String get() = values.getValue("background-color")
    public val opacity: String get() = values.getValue("opacity")
    public val fontSize: String get() = values.getValue("font-size")
    public val fontFamily: String get() = values.getValue("font-family")
    public val fontWeight: String get() = values.getValue("font-weight")
    public val fontStyle: String get() = values.getValue("font-style")
    public val lineHeight: String get() = values.getValue("line-height")
    public val textAlign: String get() = values.getValue("text-align")
    public val textDecoration: String get() = values.getValue("text-decoration")
    public val borderRadius: String get() = values.getValue("border-radius")
    public val paddingTop: String get() = values.getValue("padding-top")
    public val paddingRight: String get() = values.getValue("padding-right")
    public val paddingBottom: String get() = values.getValue("padding-bottom")
    public val paddingLeft: String get() = values.getValue("padding-left")
    public val marginLeft: String get() = values.getValue("margin-left")
    public val marginRight: String get() = values.getValue("margin-right")
    public val maxWidth: String get() = values.getValue("max-width")
    public val width: String get() = values.getValue("width")
    public val objectFit: String get() = values.getValue("object-fit")
    public val objectPosition: String get() = values.getValue("object-position")
}

/**
 * Capture the final HTML document in the same worker that ran its scripts and loaded its styles.
 * Uses the bundled renderer, the backend's normal network policy and the same limits as
 * [DomBackend.renderWithTrace]. Fails for a custom renderer or a non-HTML final response.
 */
@ExperimentalDomBrowserApi
public suspend fun DomBackend.renderWithPreview(request: BrowserRequest): DomPreview {
    val capture = LayoutCapture(preview = true)
    val backend = withRenderer { renderer ->
        require(renderer is BundledRenderer) { "A preview requires BundledRenderer" }
        ScriptRenderer { url, html, steps, services ->
            renderer.render(url, html, steps, services, capture)
        }
    }
    val trace = backend.renderWithTrace(request)
    return capture.preview(trace)
}

private const val MAX_NUMBER_DIGITS = 7

@OptIn(ExperimentalDomBrowserApi::class)
internal class PreviewReader(private val source: String) {
    private var cursor = 0

    fun decode(layout: DomLayout, result: String?, trace: DomTrace?): DomPreview {
        val dictionary = mutableListOf<DomStyle>()
        var remaining = PreviewWire.STYLE_CHARS
        val styles = buildList {
            repeat(layout.boxes.size) {
                val index = number(dictionary.size)
                if (index == dictionary.size) {
                    val values = PreviewWire.properties.associateWith {
                        field(minOf(remaining, PreviewWire.VALUE_CHARS)).also { value -> remaining -= value.length }
                    }
                    dictionary.add(DomStyle(values))
                }
                add(dictionary[index])
            }
        }
        remaining = PreviewWire.TEXT_CHARS
        val runs = buildList {
            while (cursor < source.lastIndex) {
                requireBrowser(size < PreviewWire.RUNS, "Too many preview runs")
                val owner = number(layout.boxes.lastIndex)
                val text = field(remaining)
                remaining -= text.length
                add(DomTextRun(owner, text))
            }
        }
        requireBrowser(cursor == source.lastIndex && source[cursor] in ".+", "Invalid preview end")
        return DomPreview(layout, styles, runs, layout.truncated || source[cursor] == '+', result, trace)
    }

    private fun number(limit: Int): Int {
        val start = cursor
        while (cursor < source.length && source[cursor] in '0'..'9' && cursor - start < MAX_NUMBER_DIGITS) cursor++
        requireBrowser(cursor > start && source.getOrNull(cursor) == ':', "Invalid preview number")
        val n = source.substring(start, cursor).toInt()
        cursor++
        requireBrowser(n <= limit, "Preview limit exceeded")
        return n
    }

    private fun field(limit: Int): String {
        val length = number(limit)
        val start = cursor
        cursor += length
        requireBrowser(cursor <= source.lastIndex, "Incomplete preview field")
        return source.substring(start, cursor)
    }
}
