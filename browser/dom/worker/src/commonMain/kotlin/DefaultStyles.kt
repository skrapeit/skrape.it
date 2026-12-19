package it.skrape.script.host

// A small user-agent stylesheet for horizontal writing. Author rules always override these defaults.
internal val defaultStyles = mapOf(
    "body" to mapOf("margin-top" to "8px", "margin-right" to "8px", "margin-bottom" to "8px", "margin-left" to "8px"),
    "p" to mapOf("margin-top" to "1em", "margin-bottom" to "1em"),
    "h1" to heading("2em", "0.67em"),
    "h2" to heading("1.5em", "0.83em"),
    "h3" to heading("1.17em", "1em"),
    "h4" to heading("1em", "1.33em"),
    "h5" to heading("0.83em", "1.67em"),
    "h6" to heading("0.67em", "2.33em"),
    "button" to mapOf(
        "font-size" to "13.3333px", "font-family" to "Arial", "font-weight" to "400",
        "box-sizing" to "border-box", "text-align" to "center",
    ),
    "pre" to mapOf("font-family" to "monospace", "margin-top" to "1em", "margin-bottom" to "1em"),
)

private fun heading(size: String, margin: String) = mapOf(
    "font-size" to size, "font-weight" to "bold", "margin-top" to margin, "margin-bottom" to margin,
)
