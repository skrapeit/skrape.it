package it.skrape.browser.protocol

/** One bounded dictionary of computed styles and text runs per preview. */
internal object PreviewWire {
    const val BYTES = 1024 * 1024
    const val STYLE_CHARS = 160 * 1024
    const val VALUE_CHARS = 256
    const val TEXT_CHARS = 48 * 1024
    const val RUNS = 2048
    const val RESULT_BYTES = 1024 * 1024

    fun read(expression: String): String = "bridge('previewResult',0,String((\n$expression\n)),'')"

    val properties = listOf(
        "display", "position", "color", "background-color",
        "opacity", "font-size", "font-family", "font-weight",
        "font-style", "line-height", "text-align", "text-decoration",
        "border-radius", "padding-top", "padding-right", "padding-bottom",
        "padding-left", "margin-left", "margin-right", "max-width",
        "width", "object-fit", "object-position",
    )
}
