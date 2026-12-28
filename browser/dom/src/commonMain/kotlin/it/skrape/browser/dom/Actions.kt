package it.skrape.browser.dom

import it.skrape.browser.BrowserStep

internal fun String.jsLiteral(): String = buildString {
    append("'")
    for (char in this@jsLiteral) append("\\u").append(char.code.toUShort().toHexString())
    append("'")
}

private fun BrowserStep.Element.findElement(): String =
    "const el=actionTarget(${selector.jsLiteral()});if(!el)throw Error('missing target');"

internal fun BrowserStep.script(advanceTimers: Boolean): String {
    val action = when (this) {
        is BrowserStep.JavaScript -> source
        is BrowserStep.WaitFor -> if (advanceTimers) "drainTasks(250);${findElement()}" else findElement()
        is BrowserStep.Click -> findElement() + "el.focus();el.click()"
        is BrowserStep.Fill -> findElement() + "fillControl(el,${value.jsLiteral()})"
        is BrowserStep.Press -> "pressEnter()"
    }
    return "(function(){\n$action\n}).call(window)"
}
